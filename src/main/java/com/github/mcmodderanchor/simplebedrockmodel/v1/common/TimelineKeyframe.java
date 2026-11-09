/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common;

import com.maydaymemory.mae.basic.BaseKeyframe;

/**
 * 时间轴事件关键帧：某一时刻要执行的编译后事件 {@link TimelineEvent}。
 */
public class TimelineKeyframe extends BaseKeyframe<TimelineEvent> {
    private final TimelineEvent event;

    public TimelineKeyframe(float timeS, TimelineEvent event) {
        super(timeS);
        this.event = event;
    }

    @Override
    public TimelineEvent getValue() {
        return event;
    }
}
