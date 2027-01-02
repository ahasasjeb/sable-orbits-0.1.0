package lvjia.nadir.minecartcheck;

import com.mojang.logging.LogUtils;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.util.Locale;

/** Actual car-to-car contact, solid bumper, and rail-support loss on the same route as the passenger runs. */
final class MinecartEdgeCases {
    private final NativeMinecarts.Lane a;
    private AbstractMinecart train;
    private MinecartChest cargo;
    private Vec3 parked;private boolean poked,railPopped,derailed,ground;
    private double trainFurthest=Double.NEGATIVE_INFINITY,cargoFurthest,departureBeforeContact,contactSep=100,down,side,finalDown;
    private int mode;
    MinecartEdgeCases(NativeMinecarts.Lane a) {this.a=a;}
    void begin(int which) {
        mode=which;trainFurthest=Double.NEGATIVE_INFINITY;cargoFurthest=departureBeforeContact=down=finalDown=side=0;contactSep=100;poked=railPopped=derailed=ground=false;
        if(mode==2) {
            cargo=(MinecartChest)a.spawn(a.p(2,0,0),Items.CHEST_MINECART);
            cargo.setItem(0,new ItemStack(Items.AMETHYST_SHARD,7));
            parked=cargo.position();train=a.spawn(a.p(-5,0,-4),Items.MINECART);
        } else if(mode==3) {
            // Occupy the cell immediately in front of the inbound rail, along local south (world +Y on four faces).
            a.set(2,0,1,Blocks.STONE);a.set(2,1,1,Blocks.STONE);
            train=a.spawn(a.p(-5,0,-4),Items.MINECART);
        } else {
            a.set(-4,-3,3,Blocks.STONE);a.set(-4,-2,3,Blocks.AIR);a.set(-4,-1,3,Blocks.STONE);
            NativeMinecarts.use(a.l,a.p(-4,-1,3),a.f.up,Items.RAIL);
            cargo=(MinecartChest)a.spawn(a.p(-4,0,3),Items.CHEST_MINECART);cargo.setItem(0,new ItemStack(Items.AMETHYST_SHARD,7));parked=cargo.position();
            a.l.removeBlock(a.p(-4,-1,3),false);railPopped=a.l.isEmptyBlock(a.p(-4,0,3));
        }
    }
    void sample(int age) {
        if(train!=null&&!train.isRemoved()) {
            var delta=train.position().subtract(Vec3.atCenterOf(a.origin));
            trainFurthest=Math.max(trainFurthest,NativeMinecarts.dot(delta,a.f.south));
        }
        if(cargo==null||cargo.isRemoved()) return;
        var d=cargo.position().subtract(parked);
        if(mode==2) {
            if(train==null)return;
            var sep=train.position().distanceTo(cargo.position());contactSep=Math.min(contactSep,sep);
            if(sep<1.4)poked=true;
            cargoFurthest=Math.max(cargoFurthest,NativeMinecarts.dot(d,a.f.south));
            if(!poked)departureBeforeContact=Math.max(departureBeforeContact,d.length());
        } else if(mode==4) {
            if(!cargo.isOnRails() && age>=1)derailed=true;
            finalDown=NativeMinecarts.dot(d,a.f.down);down=Math.max(down,finalDown);
            side=Math.max(side,Math.hypot(NativeMinecarts.dot(d,a.f.east),NativeMinecarts.dot(d,a.f.south)));
            if(age>=65)ground|=cargo.onGround();
        }
    }
    boolean evaluate(int which) {
        boolean stock=cargo!=null && !cargo.isRemoved()&&cargo.tickCount>20&&cargo.getItem(0).is(Items.AMETHYST_SHARD)&&cargo.getItem(0).getCount()==7;
        boolean ok=switch(which) {
            case 2 -> stock && poked && departureBeforeContact<.15 && cargoFurthest>.35 && contactSep>.1;
            case 3 -> train!=null && !train.isRemoved() && train.tickCount>20 && trainFurthest>-.55 && trainFurthest<.09;
            case 4 -> stock && railPopped && derailed && ground && down>1.98 && down<2.15 && finalDown>1.98 && side<.12;
            default -> false;
        };
        LogUtils.getLogger().info(String.format(Locale.ROOT,"CART_EDGE %s %s stock=%s rolled=%.4f contactSep=%.4f waitingDrift=%.4f leadZ=%.4f railRemoved=%s off=%s finalDrop=%.4f sideways=%.4f grounded=%s %s",a.label,
         which==2?"car-to-car":which==3?"solid-bumper":"derail",stock,cargoFurthest,contactSep,departureBeforeContact,trainFurthest,railPopped,derailed,finalDown,side,ground,ok?"PASS":"FAIL"));
        return ok;
    }
    void clean() {if(train!=null)train.discard();if(cargo!=null)cargo.discard();train=null;cargo=null;}
}
