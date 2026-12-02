package com.tacz.guns.client.renderer.scope;

import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;

import java.util.List;

/**
 * M158：瞄具镜框的形状参数（超椭圆）。
 *
 * <p><b>为什么不是真几何。</b>1.20.1 的镜框是「目镜板减去镜孔圆」，外轮廓等于目镜几何
 * 在屏幕上的剪影。理论上把目镜重绘成遮罩就能照抄（试过，已废弃）：1.20.1 的开镜姿态
 * 把眼点压到目镜口上，目镜剪影正好占满镜孔；端口的 ADS 姿态仍是「一臂距离」
 * （{@code SCOPE_ADS_Z = -0.72}），实测目镜投影半径只有解析镜孔的 <b>37%</b>，
 * 拿它当遮罩只会得到一个缩在中间的小圆点。要修就得重做开镜姿态 —— 那是 M130–M137
 * 反复权衡后明确放弃的方向（枪体会整体缩小、远近随进度漂移）。
 *
 * <p><b>所以只取形状、不取位置和大小。</b>把目镜立方体投到 XY 平面（开镜时视线沿 -Z，
 * 这个平面就是玩家看到的那个面），量两件事：
 * <ul>
 *   <li>{@link #aspect()}：宽高比 —— 扁镜（C79、AMG-10）比圆镜宽；</li>
 *   <li>{@link #exponent()}：超椭圆指数 —— 2 是椭圆/圆，越大越接近方形。
 *       取值看四个角被几何填满的程度：圆筒目镜角上是空的（→2），方盒机匣角是实的（→6）。</li>
 * </ul>
 * 于是 ACOG/8x 这类圆筒仍是圆框，Elcan/全息这类方盒变成圆角方框，C79 变成宽扁框 ——
 * 这正是用户说的「不同形状的瞄具不该都是一个圆」。
 */
public record ScopeFrameShape(float exponent, float aspect) {
    /** 没有目镜几何时的兜底：正圆。 */
    public static final ScopeFrameShape ROUND = new ScopeFrameShape(2.0F, 1.0F);

    private static final int GRID = 24;
    /** 角区占 bbox 的比例：判断「角上有没有几何」时只看最外圈这一块。 */
    private static final float CORNER_FRACTION = 0.22F;

    public static ScopeFrameShape of(List<List<BedrockPart>> ocularPaths) {
        if (ocularPaths == null || ocularPaths.isEmpty()) {
            return ROUND;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        // 先把所有目镜立方体的 XY 矩形收集起来（含父链平移），顺便求并集包围盒。
        List<float[]> rects = new java.util.ArrayList<>();
        for (List<BedrockPart> path : ocularPaths) {
            float ox = 0.0F, oy = 0.0F;
            for (int i = 0; i < path.size(); i++) {
                BedrockPart part = path.get(i);
                ox += part.x;
                oy += part.y;
                if (i != path.size() - 1) {
                    continue;
                }
                collect(part, ox, oy, rects);
            }
        }
        if (rects.isEmpty()) {
            return ROUND;
        }
        for (float[] r : rects) {
            minX = Math.min(minX, r[0]);
            minY = Math.min(minY, r[1]);
            maxX = Math.max(maxX, r[2]);
            maxY = Math.max(maxY, r[3]);
        }
        float w = maxX - minX;
        float h = maxY - minY;
        if (w <= 1.0E-4F || h <= 1.0E-4F) {
            return ROUND;
        }

        // 归一化到 [-1,1] 的方格后再栅格化，角区占比才有可比性。
        boolean[][] filled = new boolean[GRID][GRID];
        for (float[] r : rects) {
            int x0 = cell((r[0] - minX) / w);
            int x1 = cell((r[2] - minX) / w);
            int y0 = cell((r[1] - minY) / h);
            int y1 = cell((r[3] - minY) / h);
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    filled[y][x] = true;
                }
            }
        }

        int cornerCells = Math.max(2, Math.round(GRID * CORNER_FRACTION));
        int cornerHit = 0;
        int cornerTotal = 0;
        int centerHit = 0;
        int centerTotal = 0;
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                boolean cornerX = x < cornerCells || x >= GRID - cornerCells;
                boolean cornerY = y < cornerCells || y >= GRID - cornerCells;
                if (cornerX && cornerY) {
                    cornerTotal++;
                    if (filled[y][x]) {
                        cornerHit++;
                    }
                }
                boolean centerX = x >= GRID / 2 - 2 && x < GRID / 2 + 2;
                boolean centerY = y >= GRID / 2 - 2 && y < GRID / 2 + 2;
                if (centerX && centerY) {
                    centerTotal++;
                    if (filled[y][x]) {
                        centerHit++;
                    }
                }
            }
        }
        // 目镜板中心是空的（就是个圈）时，角区占比没有意义 —— 按圆处理。
        float centerFill = centerTotal == 0 ? 0.0F : (float) centerHit / centerTotal;
        if (centerFill < 0.35F) {
            return new ScopeFrameShape(2.0F, clampAspect(w / h));
        }
        float cornerFill = cornerTotal == 0 ? 0.0F : (float) cornerHit / cornerTotal;
        // 2（圆）→ 6（方）：角区填满一半就明显偏方了，指数给到 4。
        float exponent = 2.0F + 4.0F * Math.min(1.0F, cornerFill / 0.75F);
        ScopeFrameShape shape = new ScopeFrameShape(exponent, clampAspect(w / h));
        if (Boolean.getBoolean("tacz.dev.maskDebug")) {
            com.tacz.guns.GunMod.LOGGER.info(
                    "[M158] frame shape: {}x{} aspect={} cornerFill={} centerFill={} -> exponent={} aspect={}",
                    w, h, w / h, cornerFill, centerFill, shape.exponent(), shape.aspect());
        }
        return shape;
    }

    private static void collect(BedrockPart part, float ox, float oy, List<float[]> out) {
        for (BedrockCube cube : part.cubes) {
            float cx0, cy0, cx1, cy1;
            if (cube instanceof BedrockCubeBox box) {
                cx0 = box.minX;
                cy0 = box.minY;
                cx1 = box.maxX;
                cy1 = box.maxY;
            } else if (cube instanceof BedrockCubePerFace perFace) {
                cx0 = perFace.minX;
                cy0 = perFace.minY;
                cx1 = perFace.maxX;
                cy1 = perFace.maxY;
            } else {
                continue;
            }
            out.add(new float[]{cx0 + ox, cy0 + oy, cx1 + ox, cy1 + oy});
        }
        for (BedrockPart child : part.children) {
            collect(child, ox + child.x, oy + child.y, out);
        }
    }

    private static int cell(float normalized) {
        int index = Math.round(normalized * (GRID - 1));
        return Math.max(0, Math.min(GRID - 1, index));
    }

    /** 宽度超过高度 2.2 倍的瞄具（AMG-10 这类）按 2.2 截断，否则框会横到出屏。 */
    private static float clampAspect(float ratio) {
        return Math.max(1.0F, Math.min(2.2F, ratio));
    }
}
