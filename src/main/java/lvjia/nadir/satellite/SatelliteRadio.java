package lvjia.nadir.satellite;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.network.Packet;
import dan200.computercraft.api.network.PacketNetwork;
import dan200.computercraft.api.network.PacketReceiver;
import dan200.computercraft.api.network.PacketSender;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** No command interpreter. Both ends must explicitly subscribe and consume events in Lua. */
public final class SatelliteRadio implements ILuaAPI, PacketReceiver, PacketSender {
    private static final Map<Integer, Set<SatelliteRadio>> LISTENERS = new ConcurrentHashMap<>();
    private static final Set<SatelliteRadio> REPEATERS = ConcurrentHashMap.newKeySet();
    // A modem callback enqueued before close must not enter a reopened channel.
    private final Map<Integer, Object> channels = new ConcurrentHashMap<>();
    private final AtomicInteger queued = new AtomicInteger();
    private final IComputerSystem computer;
    private volatile PacketNetwork wireless;
    private volatile Vec3 position = Vec3.ZERO;
    private volatile ServerLevel level;
    private volatile boolean relay;
    private volatile int session;

    SatelliteRadio(IComputerSystem computer) {
        this.computer = computer;
    }

    @Override public String[] getNames() { return new String[]{"satcom"}; }

    @LuaFunction(mainThread = true)
    public final synchronized void open(int channel) throws LuaException {
        validate(channel);
        if (channels.containsKey(channel)) return;
        if (channels.size() >= 16) throw new LuaException("16 channels already open");
        channels.put(channel, new Object());
        refresh();
        LISTENERS.compute(channel, (id, listeners) -> {
            if (listeners == null) listeners = ConcurrentHashMap.newKeySet();
            listeners.add(this);
            return listeners;
        });
    }

    @LuaFunction(mainThread = true)
    public final synchronized void relay(boolean enable) throws LuaException {
        if (enable) {
            var body = OrbitComputers.onboard(computer);
            if (body == null) throw new LuaException("Repeaters require a satellite");
            if (!flight(body).spend(1)) throw new LuaException("Battery low");
            level = computer.getLevel();
            relay = true;
            REPEATERS.add(this);
        } else {
            stopRelay();
        }
    }

    @LuaFunction(mainThread = true)
    public final synchronized void close(int channel) {
        if (channels.remove(channel) == null) return;
        unsubscribe(channel);
        if (channels.isEmpty()) disconnect();
    }

    private void unsubscribe(int channel) {
        LISTENERS.computeIfPresent(channel, (id, listeners) -> {
            listeners.remove(this);
            return listeners.isEmpty() ? null : listeners;
        });
    }

    private void stopRelay() {
        if (relay) REPEATERS.remove(this);
        relay = false;
    }

    @Override public synchronized void shutdown() {
        for (int channel : channels.keySet()) unsubscribe(channel);
        channels.clear();
        stopRelay();
        disconnect();
    }

    private void disconnect() {
        var network = wireless;
        if (network == null) return;
        wireless = null;
        session++;
        network.removeReceiver(this);
    }

    @Override public synchronized void update() {
        if (!channels.isEmpty() || relay) refresh();
    }

    private void refresh() {
        level = computer.getLevel();
        var craft = OrbitComputers.onboard(computer);
        if (craft == null) {
            disconnect();
            stopRelay();
            return;
        }
        if (channels.isEmpty()) return;
        var center = radioPosition(craft);
        position = new Vec3(center.x, center.y, center.z);
        if (wireless == null) {
            wireless = ComputerCraftAPI.getWirelessNetwork(level.getServer());
            wireless.addReceiver(this);
        }
    }

    private static Satellite flight(ServerSubLevel body) {
        ServerLevel level = body.getLevel();
        return Nadir.system(level, SubLevelContainer.getContainer(level)).computer(body.getUniqueId());
    }

    private static Vector3d radioPosition(ServerSubLevel body) {
        if (OrbitalSpace.active(body)) return Nadir.center(body);
        var container = SubLevelContainer.getContainer(body.getLevel());
        var contact = Nadir.system(body.getLevel(), container).contact(container, body.getUniqueId());
        return contact == null ? Nadir.center(body) : contact.center();
    }

    private static void validate(int channel) throws LuaException {
        if (channel < 0 || channel > 65535) throw new LuaException("Expected channel 0..65535");
    }

    // A surface antenna rotates and moves with its own face. Other dimensions
    // route through the reference Earth station used by the flight lab.
    private static List<PowerBus> path(ServerSubLevel body, Level peerLevel, Vec3 peer, double cost) {
        ServerLevel space = body.getLevel();
        var container = SubLevelContainer.getContainer(space);
        var solar = Nadir.system(space, container);
        var source = radioPosition(body);
        Vector3d destination;
        var location = peerLevel == space ? Sable.HELPER.projectOutOfSubLevel(space, peer) : peer;
        if (peerLevel == space) {
            destination = new Vector3d(location.x, location.y, location.z);
            var plot = Sable.HELPER.getContaining(space, BlockPos.containing(peer));
            if (plot != null) OrbitalSpace.global(plot, destination);
        } else {
            var earth = solar.find(container, Celestial.EARTH);
            if (earth == null) return null;
            destination = Celestial.center(earth, earth.logicalPose())
                    .add(Celestial.EARTH.side * Math.sqrt(3) * 0.5 + 1, 0, 0);
        }
        solar.sight.sample(solar, container);
        return RadioPath.find(source, destination, () -> repeaters(body), cost,
                (a, b) -> solar.sight.clear(a, b, null));
    }

    private static List<RadioPath.Node> repeaters(ServerSubLevel body) {
        if (REPEATERS.isEmpty()) return List.of();
        var space = body.getLevel();
        List<RadioPath.Node> nodes = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (var radio : REPEATERS) {
            if (!radio.relay || radio.level != space) continue;
            var craft = OrbitComputers.onboard(radio.computer);
            if (craft == null || craft == body || !seen.add(craft.getUniqueId())) continue;
            nodes.add(new RadioPath.Node(radioPosition(craft), flight(craft).power));
        }
        return nodes;
    }

    static boolean deliverable(ServerSubLevel body, Level level, Vec3 pos, int bytes) {
        double cost = 0.5 + bytes / 2048.0;
        var via = path(body, level, pos, cost);
        if (via == null) return false;
        for (var power : via) power.spend(cost);
        return true;
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> link() throws LuaException {
        var body = OrbitComputers.onboard(computer);
        if (body == null) throw new LuaException("Link telemetry requires a satellite");
        var ground = body.getLevel().getServer().overworld();
        var route = path(body, ground, Vec3.atCenterOf(ground.getSharedSpawnPos()), 0.5);
        return Map.of("connected", route != null && flight(body).power.charge >= 1,
                "relays", route == null ? -1 : route.size(), "range", RadioPath.RANGE, "repeater", relay);
    }

    @LuaFunction(mainThread = true)
    public final void transmit(int channel, int reply, String message) throws LuaException {
        validate(channel);
        validate(reply);
        if (message.length() > 16384) throw new LuaException("Maximum packet size is 16384 bytes");
        var body = OrbitComputers.onboard(computer);
        level = computer.getLevel();
        if (body != null && !flight(body).spend(1 + message.length() / 1024.0)) throw new LuaException("Battery low");
        for (var listener : LISTENERS.getOrDefault(channel, Set.of())) {
            if (listener == this || listener.level.getServer() != level.getServer() || !listener.channels.containsKey(channel)) continue;
            var other = OrbitComputers.onboard(listener.computer);
            if (body == other) continue;
            ServerSubLevel end = body == null ? other : body;
            var peer = body == null ? computer : listener.computer;
            var receiver = other == null ? null : flight(other);
            if (receiver != null && receiver.power.charge < 0.1) continue;
            if (!deliverable(end, peer.getLevel(), Vec3.atCenterOf(peer.getPosition()), message.length())) continue;
            if (receiver != null && !receiver.spend(0.1)) continue;
            listener.computer.queueEvent("satcom_message", channel, reply, message, "link");
        }
        if (body != null) {
            var center = radioPosition(body);
            position = new Vec3(center.x, center.y, center.z);
            ComputerCraftAPI.getWirelessNetwork(level.getServer()).transmitInterdimensional(new Packet(channel, reply, message, this));
        }
    }

    // Vanilla CC broadcasts do not expose a recipient predicate. Only filter our own transmissions.
    public static boolean blocked(Object receiver, Object rawPacket) {
        if (!(rawPacket instanceof Packet p) || !(p.sender() instanceof SatelliteRadio sender)) return false;
        if (receiver instanceof SatelliteRadio || !(receiver instanceof PacketReceiver target)) return true;
        if (receiver instanceof dan200.computercraft.shared.peripheral.modem.ModemPeripheral modem) {
            try {
                if (!modem.isOpen(p.channel())) return true;
            } catch (LuaException invalidChannel) {
                return true;
            }
        }
        var body = OrbitComputers.onboard(sender.computer);
        return body == null || !deliverable(body, target.getLevel(), target.getPosition(), ((String) p.payload()).length());
    }

    @Override public Level getLevel() { return level; }
    @Override public Vec3 getPosition() { return position; }
    @Override public String getSenderID() { return computer.getID() + "_satcom"; }
    @Override public double getRange() { return 0; }
    @Override public boolean isInterdimensional() { return true; }
    @Override public void receiveSameDimension(Packet packet, double distance) { receiveDifferentDimension(packet); }

    // CC may invoke receiver methods on a computer thread. Limit queued work and never read plots there.
    @Override public void receiveDifferentDimension(Packet packet) {
        int stamp = session;
        if (packet.sender() instanceof SatelliteRadio || wireless == null
                || !(packet.payload() instanceof String message) || message.length() > 16384) return;
        Object subscription = channels.get(packet.channel());
        if (subscription == null) return;
        Level source = packet.sender().getLevel();
        Vec3 point = packet.sender().getPosition();
        if (source == null || point == null) return;
        if (queued.incrementAndGet() > 32) {
            queued.decrementAndGet();
            return;
        }
        level.getServer().execute(() -> {
            try {
                if (session != stamp || channels.get(packet.channel()) != subscription) return;
                var body = OrbitComputers.onboard(computer);
                if (body == null) return;
                var receiver = flight(body);
                if (receiver.power.charge >= 0.1
                        && deliverable(body, source, point, message.length()) && receiver.spend(0.1))
                    computer.queueEvent("satcom_message", packet.channel(), packet.replyChannel(), message, "modem");
            } finally {
                queued.decrementAndGet();
            }
        });
    }
}
