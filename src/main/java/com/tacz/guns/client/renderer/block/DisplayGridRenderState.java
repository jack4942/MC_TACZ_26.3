package com.tacz.guns.client.renderer.block;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.Direction;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 展示柜 / 挂板共用的「网格物品」渲染状态。
 *
 * <p>26.3 把 BER 拆成两段：{@code extractRenderState} 只能读方块实体、把数据拷进状态，
 * {@code submit} 阶段<b>不允许</b>再碰 {@code BlockEntity}（甚至连 {@code blockState} 都读不到，
 * 它在 {@code BlockEntityRenderState} 里是私有的）。所以朝向、旋转、光照、物品模型状态
 * 都要在这里落一份。
 */
@OnlyIn(Dist.CLIENT)
public class DisplayGridRenderState extends BlockEntityRenderState {
    public Direction[] facings = new Direction[0];
    public float[] rotations = new float[0];
    public int[] lights = new int[0];
    public ItemStackRenderState[] items = new ItemStackRenderState[0];
    /** 该槽位已被 VBO 网格路径接管（{@link DisplayGunMeshGroup}），普通渲染应跳过。 */
    public boolean[] meshHandled = new boolean[0];

    public void ensureCapacity(int slots) {
        if (items.length >= slots) {
            return;
        }
        Direction[] facings = new Direction[slots];
        float[] rotations = new float[slots];
        int[] lights = new int[slots];
        ItemStackRenderState[] items = new ItemStackRenderState[slots];
        boolean[] meshHandled = new boolean[slots];
        System.arraycopy(this.facings, 0, facings, 0, this.facings.length);
        System.arraycopy(this.rotations, 0, rotations, 0, this.rotations.length);
        System.arraycopy(this.lights, 0, lights, 0, this.lights.length);
        System.arraycopy(this.items, 0, items, 0, this.items.length);
        System.arraycopy(this.meshHandled, 0, meshHandled, 0, this.meshHandled.length);
        this.facings = facings;
        this.rotations = rotations;
        this.lights = lights;
        this.items = items;
        this.meshHandled = meshHandled;
    }
}
