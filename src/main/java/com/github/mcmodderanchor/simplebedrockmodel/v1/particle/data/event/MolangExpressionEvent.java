/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.event;

import com.github.mcmodderanchor.simplebedrockmodel.v1.molang.runtime.MolangExpression;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleMolangEnvironment;

/**
 * Molang 表达式事件节点。触发时执行 Molang 表达式。
 *
 * @param expression         原始表达式字符串（调试用）
 * @param compiledExpression 预编译的表达式
 */
public record MolangExpressionEvent(String expression, MolangExpression compiledExpression) implements IEventNode {

    public static MolangExpressionEvent of(String expression, ParticleMolangEnvironment molang) {
        if (expression == null || expression.isEmpty()) {
            return new MolangExpressionEvent("", MolangExpression.constant(0));
        }
        return new MolangExpressionEvent(expression, molang.compile(expression));
    }
}
