package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.renderer.scope.ScopeLensRenderer;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.client.sound.SoundPlayManager;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;

@EventBusSubscriber(value = Dist.CLIENT)
public class ReloadResourceEvent {
    public static final Identifier BLOCK_ATLAS_TEXTURE = Identifier.parse("textures/atlas/blocks.png");

    @SubscribeEvent
    public static void onTextureStitchEventPost(TextureAtlasStitchedEvent event) {
        if (BLOCK_ATLAS_TEXTURE.equals(event.getAtlas().location())) {
            // InternalAssetLoader 需要加载一些默认的动画、模型，需要先于枪包加载。
            InternalAssetLoader.onResourceReload();
            SoundPlayManager.clearSoundResourceCache();
            // M101: ScopePass 缓存了 FeatureRenderDispatcher（内含 AtlasManager 引用）。
            // 资源重载后原版会重建 atlas，旧 dispatcher 持有失效引用，下一帧镜片合成会
            // 拿旧图集纹理导致几何/纹理错乱。这里主动释放，下一帧 dispatcher() 按需重建。
            // 与 LoggingOut 的 close 兜底同源，close 本身幂等。
            ScopeLensRenderer.close();
            GunMod.LOGGER.info("[M101] scope render cache closed on resource reload (atlas stitch)");
        }
    }
}
