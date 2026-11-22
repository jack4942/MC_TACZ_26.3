package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.tacz.guns.GunMod;
import net.minecraft.client.Minecraft;

/**
 * M114：组合镜专用的独立 stencil 深度附件。
 *
 * <p>为什么要独立：26.3 原版在 Vulkan + OIT（improvedTransparency）下，主渲染目标
 * 的深度格式一旦带 stencil（NeoForge {@code ConfigureMainRenderTargetEvent.enableStencil()}
 * 会把 {@code D32_FLOAT} 换成 {@code D32_FLOAT_S8_UINT}），云/半透明 OIT 的深度边界就会
 * 失效，表现为天空白云穿透山体/建筑（实测 A/B：stencil ON 穿透，OFF 正常）。
 *
 * <p>解决：主目标恢复纯深度 {@code D32_FLOAT}，另建一张只给组合镜模板段用的
 * 深度-stencil target。scope 的颜色仍写主目标（保证可见），深度/模板附件指向这里。
 * 因为模板段绝大多数关闭深度测试（write/mask/division），只有镜身 body 用一次
 * GREATER_THAN_OR_EQUAL，所以只需在段序列开始前把主深度 blit 进来一次即可保持遮挡。
 */
public final class ScopeStencilTarget {
    private static TextureTarget target;

    private ScopeStencilTarget() {
    }

    /** 返回可用于 scope pass 的 depth-stencil 附件视图；尺寸随主目标变化自动重建。 */
    public static RenderTarget getOrCreate(int width, int height) {
        if (target == null) {
            target = new TextureTarget("tacz_scope_stencil", width, height,
                    GpuFormat.RGBA8_UNORM, GpuFormat.D24_UNORM_S8_UINT);
            GunMod.LOGGER.info("[M114] scope stencil target created: {}x{} D24_UNORM_S8_UINT", width, height);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height);
        }
        return target;
    }

    /** 主线程渲染期调用，返回当前 target 的 depth view（保证已按主目标尺寸就绪）。 */
    public static RenderTarget ensureForMain() {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.gameRenderer == null ? null : minecraft.gameRenderer.mainRenderTarget();
        int width = main != null && main.width > 0 ? main.width : 854;
        int height = main != null && main.height > 0 ? main.height : 480;
        return getOrCreate(width, height);
    }

    /** 资源重载/世界退出时释放，避免跨会话持有旧尺寸附件。 */
    public static void close() {
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
