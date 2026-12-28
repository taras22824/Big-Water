package bigwater;

import java.nio.ByteBuffer;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockFluidRenderer;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

/**
 * Lets vanilla build the fluid geometry, then moves the texture coordinates of the new
 * vertices onto a large sprite, choosing the part of it by the block's world position.
 */
public class BigFluidRenderer extends BlockFluidRenderer {

    /** Blocks covered by one texture repeat. Flow textures use half as many pixels per step. */
    private static final int STILL_PERIOD = 4;
    private static final int FLOW_PERIOD = 8;

    public BigFluidRenderer(BlockColors colors) {
        super(colors);
    }

    @Override
    public boolean renderFluid(IBlockAccess world, IBlockState state, BlockPos pos, BufferBuilder buffer) {
        int first = buffer.getVertexCount();
        boolean rendered = super.renderFluid(world, state, pos, buffer);
        int last = buffer.getVertexCount();

        if (rendered && last - first >= 4) {
            String fluid = state.getMaterial() == Material.LAVA ? "lava" : "water";
            TextureMap map = Minecraft.getMinecraft().getTextureMapBlocks();
            TextureAtlasSprite still = map.getAtlasSprite("minecraft:blocks/" + fluid + "_still");
            TextureAtlasSprite flow = map.getAtlasSprite("minecraft:blocks/" + fluid + "_flow");
            TextureAtlasSprite bigStill = map.getAtlasSprite("bigwater:blocks/" + fluid + "_still");
            TextureAtlasSprite bigFlow = map.getAtlasSprite("bigwater:blocks/" + fluid + "_flow");

            for (int quad = first; quad + 4 <= last; quad += 4) {
                remap(buffer, quad, pos, still, flow, bigStill, bigFlow);
            }
        }
        return rendered;
    }

    private static void remap(BufferBuilder buffer, int quad, BlockPos pos,
                              TextureAtlasSprite still, TextureAtlasSprite flow,
                              TextureAtlasSprite bigStill, TextureAtlasSprite bigFlow) {
        VertexFormat format = buffer.getVertexFormat();
        ByteBuffer data = buffer.getByteBuffer();
        int stride = format.getSize();
        int uvOffset = format.getUvOffsetById(0);

        float[] x = new float[4], y = new float[4], z = new float[4];
        float[] u = new float[4], v = new float[4];
        float midU = 0, midV = 0;
        for (int i = 0; i < 4; i++) {
            int at = (quad + i) * stride;
            x[i] = data.getFloat(at);
            y[i] = data.getFloat(at + 4);
            z[i] = data.getFloat(at + 8);
            u[i] = data.getFloat(at + uvOffset);
            v[i] = data.getFloat(at + uvOffset + 4);
            midU += u[i] / 4;
            midV += v[i] / 4;
        }

        TextureAtlasSprite from;
        TextureAtlasSprite to;
        int period;
        float unitsPerBlock; // vanilla sprite units (0..16) covered by one block
        if (contains(still, midU, midV)) {
            from = still;
            to = bigStill;
            period = STILL_PERIOD;
            unitsPerBlock = 16;
        } else if (contains(flow, midU, midV)) {
            from = flow;
            to = bigFlow;
            period = FLOW_PERIOD;
            unitsPerBlock = 8;
        } else {
            return; // e.g. the water overlay next to glass
        }

        for (int i = 0; i < 4; i++) {
            u[i] = from.getUnInterpolatedU(u[i]) / unitsPerBlock;
            v[i] = from.getUnInterpolatedV(v[i]) / unitsPerBlock;
        }

        float minY = Math.min(Math.min(y[0], y[1]), Math.min(y[2], y[3]));
        float maxY = Math.max(Math.max(y[0], y[1]), Math.max(y[2], y[3]));
        float spanX = span(x);
        float spanZ = span(z);
        // Side faces are flat along X or Z and have some height.
        boolean side = (spanX < 0.01F || spanZ < 0.01F) && maxY - minY > 0.0001F;

        if (side) {
            boolean alongX = spanX > spanZ;
            float[] a = alongX ? x : z;
            int blockA = alongX ? pos.getX() : pos.getZ();
            // Does U grow with the coordinate or against it? Depends on which way the face looks.
            float direction = 0;
            for (int i = 1; i < 4; i++) {
                direction += (a[i] - a[0]) * (u[i] - u[0]);
            }
            int column = mod(direction >= 0 ? blockA : -blockA, period);
            int row = mod(-pos.getY(), period);
            for (int i = 0; i < 4; i++) {
                u[i] += column;
                v[i] += row;
            }
        } else {
            // Top and bottom: vanilla rotates the texture with the flow. Read that rotation
            // from two edges of the quad and apply it to the world position.
            float ax = x[1] - x[0], az = z[1] - z[0];
            float bx = x[2] - x[0], bz = z[2] - z[0];
            float det = ax * bz - az * bx;
            if (Math.abs(det) < 1.0E-4F) {
                return;
            }
            float au = u[1] - u[0], av = v[1] - v[0];
            float bu = u[2] - u[0], bv = v[2] - v[0];
            float uByX = (au * bz - bu * az) / det, uByZ = (bu * ax - au * bx) / det;
            float vByX = (av * bz - bv * az) / det, vByZ = (bv * ax - av * bx) / det;

            float centerX = pos.getX() + 0.5F;
            float centerZ = pos.getZ() + 0.5F;
            shift(u, uByX * centerX + uByZ * centerZ, period);
            shift(v, vByX * centerX + vByZ * centerZ, period);
        }

        for (int i = 0; i < 4; i++) {
            int at = (quad + i) * stride + uvOffset;
            data.putFloat(at, to.getInterpolatedU(clamp(u[i] / period) * 16));
            data.putFloat(at + 4, to.getInterpolatedV(clamp(v[i] / period) * 16));
        }
    }

    /** Re-centres the quad's coordinates on the given point, keeping the quad inside the sprite. */
    private static void shift(float[] coords, float center, int period) {
        float middle = (coords[0] + coords[1] + coords[2] + coords[3]) / 4;
        float half = 0;
        for (float c : coords) {
            half = Math.max(half, Math.abs(c - middle));
        }
        float target = center % period;
        if (target < 0) {
            target += period;
        }
        target = Math.max(half, Math.min(period - half, target));
        for (int i = 0; i < 4; i++) {
            coords[i] += target - middle;
        }
    }

    private static boolean contains(TextureAtlasSprite sprite, float u, float v) {
        return u >= sprite.getMinU() && u <= sprite.getMaxU() && v >= sprite.getMinV() && v <= sprite.getMaxV();
    }

    private static float span(float[] values) {
        return Math.max(Math.max(values[0], values[1]), Math.max(values[2], values[3]))
                - Math.min(Math.min(values[0], values[1]), Math.min(values[2], values[3]));
    }

    private static int mod(int value, int by) {
        return ((value % by) + by) % by;
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }
}
