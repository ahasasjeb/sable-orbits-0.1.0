package dev.sableorbits;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** The plot owns its mask for as long as its blocks are loaded. */
public final class FragmentPieces {
    public interface Plot {
        FragmentPieces sableOrbits$pieces();
        void sableOrbits$pieces(FragmentPieces pieces);
    }

    private final BlockPos anchor;
    private final List<Fragments.Piece> shape;
    private long mask;

    private FragmentPieces(ServerSubLevel body, List<Fragments.Piece> shape) {
        anchor = body.getPlot().getCenterBlock();
        this.shape = shape;
        for (int i = 0; i < shape.size(); i++) {
            var piece = shape.get(i);
            if (body.getLevel().getBlockState(anchor.offset(piece.offset())).is(piece.block())) mask |= 1L << i;
        }
    }

    static long mask(ServerSubLevel body, Celestial type, boolean expanded) {
        Plot plot = (Plot) body.getPlot();
        FragmentPieces pieces = plot.sableOrbits$pieces();
        if (pieces == null) {
            pieces = new FragmentPieces(body, Fragments.shape(type, body.getUniqueId(), expanded));
            plot.sableOrbits$pieces(pieces);
        }
        return pieces.mask;
    }

    public void changed(BlockPos pos, BlockState state) {
        int x = pos.getX() - anchor.getX();
        int y = pos.getY() - anchor.getY();
        int z = pos.getZ() - anchor.getZ();
        for (int i = 0; i < shape.size(); i++) {
            var piece = shape.get(i);
            var offset = piece.offset();
            if (offset.getX() != x || offset.getY() != y || offset.getZ() != z) continue;
            if (state.is(piece.block())) mask |= 1L << i;
            else mask &= ~(1L << i);
            return;
        }
    }
}
