package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.Random;

public class BedrockPart {
    @Nullable
    public final String name;
    public final ObjectList<BedrockCube> cubes = new ObjectArrayList<>();
    public final ObjectList<BedrockPart> children = new ObjectArrayList<>();
    public float x;
    public float y;
    public float z;
    public float xRot;
    public float yRot;
    public float zRot;
    public float offsetX;
    public float offsetY;
    public float offsetZ;
    public boolean visible = true;
    public boolean illuminated = false;
    public boolean mirror;
    /**
     * 绘制期抑制标记（含整棵子树）。
     *
     * <p>与 {@link #visible} 是两件事：{@code visible} 是模型的长期状态，而
     * {@code submitPathOn} 会在绘制回调里把它临时打开，所以不能用它表达
     * 「这一次提交不要颜色」。本标记只由提交方在<b>绘制回调内部</b>临时置位
     * （见 {@code BedrockModel#submit} 的 {@code collectDrawSuppressions} 钩子），
     * 绘制结束立刻复位，不影响下一次绘制。
     */
    public boolean drawSuppressed = false;
    /**
     * 通常用于动画旋转。
     */
    public Quaternionf additionalQuaternion = new Quaternionf(0, 0, 0, 1);
    public float xScale = 1;
    public float yScale = 1;
    public float zScale = 1;
    protected BedrockPart parent;
    private float initRotX;
    private float initRotY;
    private float initRotZ;

    public BedrockPart(@Nullable String name) {
        this.name = name;
    }

    public void setPos(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /**
     * 26.3 两阶段渲染下的绘制：顶点消费者由提交节点在绘制阶段给出，
     * 渲染类型 / 光照 / 色调都从 {@link BedrockRenderContext} 读取。
     */
    public void render(PoseStack poseStack, VertexConsumer consumer, BedrockRenderContext context) {
        if (this.drawSuppressed) {
            return;
        }
        int cubePackedLight = context.light();
        VertexConsumer cubeConsumer = consumer;
        if (illuminated) {
            // 最大亮度
            cubePackedLight = LightCoordsUtil.FULL_BRIGHT;
            cubeConsumer = UnshadedVertexConsumer.wrap(consumer);
        }
        if (this.visible) {
            if (!this.cubes.isEmpty() || !this.children.isEmpty()) {
                poseStack.pushPose();
                this.translateAndRotateAndScale(poseStack);
                this.compile(poseStack.last(), cubeConsumer, cubePackedLight, context.overlay(),
                        context.red(), context.green(), context.blue(), context.alpha());

                BedrockRenderContext childContext = context.withLight(cubePackedLight);
                for (BedrockPart part : this.children) {
                    // 保持虚分派：功能骨骼（FunctionalBedrockPart）靠重写 render 生效
                    part.render(poseStack, cubeConsumer, childContext);
                }

                poseStack.popPose();
            }
        }
    }

    /**
     * 直接往给定顶点消费者里画整棵骨骼树（不经过提交节点）。
     * 只给「顶点消费者已经由调用方持有」的场合用，例如 GUI 预览、
     * 由 {@code submitCustomGeometry} 回调内部转发的绘制。
     */
    public void compileTree(PoseStack poseStack, VertexConsumer consumer, int light, int overlay,
                            float red, float green, float blue, float alpha) {
        if (this.drawSuppressed) {
            return;
        }
        int cubePackedLight = light;
        VertexConsumer cubeConsumer = consumer;
        if (illuminated) {
            // 最大亮度
            cubePackedLight = LightCoordsUtil.FULL_BRIGHT;
            cubeConsumer = UnshadedVertexConsumer.wrap(consumer);
        }
        if (this.visible) {
            if (!this.cubes.isEmpty() || !this.children.isEmpty()) {
                poseStack.pushPose();
                this.translateAndRotateAndScale(poseStack);
                this.compile(poseStack.last(), cubeConsumer, cubePackedLight, overlay, red, green, blue, alpha);

                for (BedrockPart part : this.children) {
                    part.compileTree(poseStack, cubeConsumer, cubePackedLight, overlay, red, green, blue, alpha);
                }

                poseStack.popPose();
            }
        }
    }

    public void translateAndRotateAndScale(PoseStack poseStack) {
        poseStack.translate(this.offsetX, this.offsetY, this.offsetZ);
        poseStack.translate((this.x / 16.0F), (this.y / 16.0F), (this.z / 16.0F));
        if (this.zRot != 0.0F) {
            poseStack.rotate(Axis.ZP.rotation(this.zRot));
        }
        if (this.yRot != 0.0F) {
            poseStack.rotate(Axis.YP.rotation(this.yRot));
        }
        if (this.xRot != 0.0F) {
            poseStack.rotate(Axis.XP.rotation(this.xRot));
        }
        poseStack.rotate(additionalQuaternion);
        poseStack.scale(xScale, yScale, zScale);
    }

    public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha) {
        for (BedrockCube bedrockCube : this.cubes) {
            bedrockCube.compile(pose, consumer, light, overlay, red, green, blue, alpha);
        }
    }

    public BedrockCube getRandomCube(Random random) {
        return this.cubes.get(random.nextInt(this.cubes.size()));
    }

    public boolean isEmpty() {
        return this.cubes.isEmpty();
    }

    public void setInitRotationAngle(float x, float y, float z) {
        this.initRotX = x;
        this.initRotY = y;
        this.initRotZ = z;
    }

    public float getInitRotX() {
        return initRotX;
    }

    public float getInitRotY() {
        return initRotY;
    }

    public float getInitRotZ() {
        return initRotZ;
    }

    public void addChild(BedrockPart model) {
        this.children.add(model);
    }

    public BedrockPart getParent() {
        return parent;
    }
}
