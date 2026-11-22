package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ConfigureMainRenderTargetEvent;

/**
 * M62：给主渲染目标补上 stencil 附件 —— A1 模板方案的硬前提。
 *
 * <p>26.3 的 {@code MainTarget} 默认深度格式是 {@code GpuFormat.D32_FLOAT}，
 * <b>不含 stencil</b>（{@code MainTarget(int,int)} 构造器字节码直接取 D32_FLOAT）。
 * NeoForge 通过 {@code ClientHooks.instantiateMainTarget} 投送本事件：只有当某个 mod
 * 调用 {@link ConfigureMainRenderTargetEvent#enableStencil()} 时才改用
 * {@code D32_FLOAT_S8_UINT}（或配置 {@code reducedDepthStencilFormat=true} 时
 * {@code D24_UNORM_S8_UINT}）。
 *
 * <p>TaCZ 的 {@code ScopeRenderTypes} 整族管线（write / mask / division / body）
 * 都在 {@code DepthStencilState} 里带 {@code StencilTest}，1.21.1 时代也是靠
 * {@code stencilFunc/stencilOp} 交错实现组合镜。没有 stencil 附件时，这些管线在
 * 自建 {@code RenderPass} 里无法按预期工作；而 {@code ScopePass.renderSegment}
 * 又明确把 {@code main.getDepthTextureView()} 当作深度/模板附件传入。
 * 静态编译完全发现不了这个缺口 —— 只有真正执行过 pass 才能暴露。
 *
 * <p>本事件是 {@code IModBusEvent}、仅客户端投送；26.3 的
 * {@code @EventBusSubscriber} 会按事件类型自动推断总线（现有
 * {@code RegisterPipelinesEvent} 订阅同类型事件且已实机生效，可参照）。
 *
 * <p>一次性 INFO 是迁移期可观测性：订阅失效是静默的，日志里看不到就说明没注册上。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class MainRenderTargetConfig {

    private MainRenderTargetConfig() {
    }

    @SubscribeEvent
    public static void onConfigureMainRenderTarget(ConfigureMainRenderTargetEvent event) {
        // M114：主目标保持 vanilla 的纯深度 D32_FLOAT。
        // 实测（Vulkan + OIT）证明：主深度带 stencil 会让云 OIT 深度边界失效，
        // 天空白云穿透山体/建筑。组合镜改由 ScopeStencilTarget 的独立
        // D24_UNORM_S8_UINT 附件提供模板位，不再污染主目标。
        //
        // dev A/B：显式 -Dtacz.dev.forceMainStencil=true 可恢复旧行为做对照。
        if (Boolean.getBoolean("tacz.dev.forceMainStencil")) {
            event.enableStencil();
            GunMod.LOGGER.info("[M114] ConfigureMainRenderTargetEvent: FORCED stencil (cloud A/B probe)");
            return;
        }
        GunMod.LOGGER.info("[M114] ConfigureMainRenderTargetEvent: main depth kept D32_FLOAT; scope uses dedicated stencil target");
    }
}
