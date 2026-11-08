package com.tacz.guns.resource.pojo.data.gun;

import com.google.common.collect.Lists;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class BuiltInAttachment {
    private final List<Identifier> attachments = Lists.newArrayList();
    @Nullable
    private Identifier defaultAttachment = null;
    @Nullable
    private Identifier displayAttachment = null;
    private boolean showIcon = true;

    public BuiltInAttachment(List<Identifier> attachments, @Nullable Identifier defaultAttachment, @Nullable Identifier displayAttachment, boolean showIcon) {
        this.attachments.addAll(attachments);
        this.defaultAttachment = defaultAttachment;
        this.displayAttachment = displayAttachment;
        this.showIcon = showIcon;
    }

    public List<Identifier> getAttachments() {
        return attachments;
    }

    @Nullable
    public Identifier getDefaultAttachment() {
        return defaultAttachment;
    }

    @Nullable
    public Identifier getDisplayAttachment() {
        return displayAttachment;
    }

    public boolean isShowIcon() {
        return showIcon;
    }
}
