package com.tacz.guns.client.gui;

import org.joml.Matrix3x2fStack;
import net.minecraft.client.renderer.RenderPipelines;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IBlock;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.components.FlatColorButton;
import com.tacz.guns.client.gui.components.GunPackList;
import com.tacz.guns.client.gui.components.smith.ImageButton;
import com.tacz.guns.client.gui.components.smith.ResultButton;
import com.tacz.guns.client.gui.components.smith.TypeButton;
import com.tacz.guns.client.renderer.other.GunPreviewRenderState;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.PackInfo;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.config.sync.SyncConfig;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.crafting.GunSmithTableRecipeIndex;
import com.tacz.guns.inventory.GunSmithTableMenu;
import com.tacz.guns.mixin.client.GuiGraphicsExtractorAccessor;
import com.tacz.guns.network.message.ClientMessageCraft;
import com.tacz.guns.resource.filter.RecipeFilter;
import com.tacz.guns.resource.pojo.data.block.TabConfig;
import com.tacz.guns.util.ContentPackOrder;
import com.tacz.guns.util.RenderHelper;
import com.tacz.guns.util.time.GunTime;
import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.ints.Int2IntArrayMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import com.mojang.blaze3d.Blaze3D;

import java.net.URI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4fStack;

import javax.annotation.Nullable;
import java.util.*;

public class GunSmithTableScreen extends AbstractContainerScreen<GunSmithTableMenu> {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/gui/gun_smith_table.png");
    private static final Identifier SIDE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/gui/gun_smith_table_side.png");

    private static final Comparator<RecipeSortKey> RECIPE_ORDER = Comparator
            .comparing(RecipeSortKey::namespace, ContentPackOrder.NAMESPACE_ORDER)
            .thenComparingInt(RecipeSortKey::sort)
            .thenComparing(RecipeSortKey::recipeId);

    private final LinkedHashMap<Identifier, TabConfig> recipeKeys = Maps.newLinkedHashMap();
    private final Map<Identifier, List<Identifier>> recipes = Maps.newLinkedHashMap();

    private int typePage;
    private Identifier selectedType = null;
    private List<Identifier> selectedRecipeList = new ArrayList<>();

    private int indexPage;
    private @Nullable RecipeHolder<GunSmithTableRecipe> selectedRecipe;
    private @Nullable Int2IntArrayMap playerIngredientCount;

    /**
     * 预览缩放：1 个 block（=16 个 bedrock 模型单位）对应的 GUI 像素数。
     *
     * <p>1.20.1 这里是 70，因为那套 {@code renderStatic} 直接吃 1/16 单位的烘焙模型
     * （70 对应「一把枪约 70 px」）；26.3 的 PiP 渲染喂的是 TaCZ 的 block 单位几何，
     * 实测一把 AK 在 30 左右正好占满 128x99 预览框，所以默认值改成 30。
     */
    private int scale = 30;
    private boolean filterEnabled = false;
    private GunPackList filterList;
    private boolean autoByHandFilterApplied = false;
    private List<FormattedCharSequence> emptyByHandFilterMessage = List.of();
    private int emptyByHandFilterMessageY;

    /**
     * M104 dev：默认枪包不含任何 {@code gun_smith_table} 配方，{@code selectedRecipe} 恒为 null，
     * 3D 预览无法验收。这里给测试夹具留一个显式预览物品；生产路径始终为 null。
     */
    private static @Nullable ItemStack devPreviewStack;
    private static int devSubmitLogs;

    /** M156：正式环境也最多留 3 条工作台空表诊断，避免刷屏。 */
    private static int M156_EMPTY_LOGS;

    public static void setDevPreviewStack(@Nullable ItemStack stack) {
        devPreviewStack = stack;
        if (Boolean.getBoolean("tacz.dev.workbenchPreview")) {
            // M105 dev：确认工作台配方的两条链路 —— 索引里有几条、结果是否真的物化成了物品。
            var all = GunSmithTableRecipeIndex.getAll();
            int materialized = 0;
            String sample = "<none>";
            for (var holder : all) {
                ItemStack result = holder.value().getResult().getResult();
                if (!result.isEmpty()) {
                    materialized++;
                    if (sample.equals("<none>")) {
                        sample = result.getItem().toString() + " x" + result.getCount();
                    }
                }
            }
            GunMod.LOGGER.info("[M105] workbench recipes: index={} materialized={} sample={}",
                    all.size(), materialized, sample);
        }
    }

    public GunSmithTableScreen(GunSmithTableMenu menu, Inventory inventory, Component title) {
        // M22: imageWidth/imageHeight are final in 26.3; use the 5-arg ctor.
        super(menu, inventory, title, 344, 186);
        this.classifyRecipes();
        this.typePage = 0;
        this.indexPage = 0;
        this.selectedRecipe = this.getSelectedRecipe(selectedRecipeList != null && !this.selectedRecipeList.isEmpty() ? this.selectedRecipeList.get(0) : null);
        this.getPlayerIngredientCount(this.selectedRecipe);
    }

    public static void drawModCenteredString(GuiGraphicsExtractor gui, Font font, Component component, int pX, int pY, int color) {
        FormattedCharSequence text = component.getVisualOrderText();
        gui.text(font, text, pX - font.width(text) / 2, pY, color, false);
    }

    private void classifyRecipes() {
        this.recipes.clear();
        this.recipeKeys.clear();
        Identifier blockId = menu.getBlockId();
        if (blockId == null) {
            return;
        }
        final boolean diag = Boolean.getBoolean("tacz.dev.workbenchDiag");
        // M156：空工作台是致命可见缺陷，不能只在 dev 开关下才留证据。
        // 这里保留一个极低噪声的常开埋点：dev 模式每次都打，正式环境最多打 3 次。
        final boolean emptyDiag = M156_EMPTY_LOGS < 3;
        Map<Identifier, List<Identifier>> recipes = Maps.newLinkedHashMap();
        Map<Identifier, TabConfig> recipeKeys = Maps.newLinkedHashMap();

        TimelessAPI.getCommonBlockIndex(blockId).ifPresent(blockIndex -> {
            var tabs = blockIndex.getData().getTabs();
            if (DefaultAssets.DEFAULT_BLOCK_ID.equals(blockId) && !SyncConfig.ENABLE_TABLE_FILTER.get()) {
                tabs = TabConfig.defaultTabs();
            }
            for (TabConfig tab : tabs) {
                recipes.put(tab.id(), Lists.newArrayList());
                recipeKeys.put(tab.id(), tab);
            }
            if (diag) {
                com.tacz.guns.GunMod.LOGGER.info("[M115] blockIndex FOUND={} tabs={} enableTableFilter={}",
                        blockId, tabs.size(), SyncConfig.ENABLE_TABLE_FILTER.get());
                com.tacz.guns.GunMod.LOGGER.info("[M156] blockId={} tabs={} indexAll={}",
                        blockId, tabs.stream().map(t -> t.id().toString()).toList(),
                        GunSmithTableRecipeIndex.getAll().size());
            }
        });
        if (recipeKeys.isEmpty() && emptyDiag) {
            com.tacz.guns.GunMod.LOGGER.warn("[M156] blockIndex MISSING for {} -> recipeKeys EMPTY -> all recipes filtered out", blockId);
        }

        List<Pair<Identifier, Identifier>> recipeIds = Lists.newArrayList();
        Map<Identifier, RecipeSortKey> recipeSortKeys = new HashMap<>();

        if (Minecraft.getInstance().level != null) {
            List<RecipeHolder<GunSmithTableRecipe>> recipeList = GunSmithTableRecipeIndex.getAll();
            Set<String> namespaces = filterList != null ? filterList.namespaceList() : null;
            int diagNs = 0, diagHand = 0, diagName = 0, diagGroup = 0;
            List<String> groupNoTabSamples = new ArrayList<>();
            for (RecipeHolder<GunSmithTableRecipe> holder : recipeList) {
                GunSmithTableRecipe recipe = holder.value();
                Identifier id = holder.id().identifier();
                if (namespaces != null && !namespaces.contains(id.getNamespace())) {
                    diagNs++;
                    continue;
                }
                if (!isSuitableForMainHand(recipe)) {
                    diagHand++;
                    continue;
                }
                if (!isNameMatch(recipe)) {
                    diagName++;
                    continue;
                }

                Identifier groupName = recipe.getResult().getGroup();
                if (recipeKeys.containsKey(groupName)) {
                    recipeIds.add(Pair.of(groupName, id));
                    recipeSortKeys.put(id, getRecipeSortKey(holder));
                } else {
                    diagGroup++;
                    // M156：无 tab 的配方必须能看清「是 group 错了还是结果没物化」。
                    // 注意先问 hasPendingRaw()，否则 getResult() 会顺手重试物化、把现场抹掉。
                    if (diag && groupNoTabSamples.size() < 8) {
                        boolean pending = recipe.getResult().hasPendingRaw();
                        String outDesc = pending ? "<pending>"
                                : (recipe.getResult().getResult().isEmpty() ? "<empty>"
                                : net.minecraft.core.registries.BuiltInRegistries.ITEM
                                        .getKey(recipe.getResult().getResult().getItem()).toString());
                        groupNoTabSamples.add(id + " group=" + groupName + " out=" + outDesc + " pending=" + pending);
                    }
                }
            }
            if (diag) {
                com.tacz.guns.GunMod.LOGGER.info("[M115] recipes total={} filtered(ns={},hand={},name={},groupNoTab={}) matched={} byHand={}",
                        recipeList.size(), diagNs, diagHand, diagName, diagGroup, recipeIds.size(),
                        filterList != null && filterList.isByHandSelected());
            }
            if (diag || (emptyDiag && recipeIds.isEmpty() && !recipeList.isEmpty())) {
                M156_EMPTY_LOGS++;
                com.tacz.guns.GunMod.LOGGER.info("[M156] table diag: blockId={} tabs={} indexAll={} matched={} dropped(ns={},hand={},noTab={}) byHand={} enableTableFilter={}",
                        blockId, recipeKeys.keySet(), recipeList.size(), recipeIds.size(),
                        diagNs, diagHand, diagGroup,
                        filterList != null && filterList.isByHandSelected(), SyncConfig.ENABLE_TABLE_FILTER.get());
                for (String sample : groupNoTabSamples) {
                    com.tacz.guns.GunMod.LOGGER.info("[M156] no-tab recipe: {}", sample);
                }
            }
        }

        TimelessAPI.getCommonBlockIndex(menu.getBlockId()).map(blockIndex -> {
            if (menu.getBlockId().equals(DefaultAssets.DEFAULT_BLOCK_ID) && !SyncConfig.ENABLE_TABLE_FILTER.get()) {
                return null;
            }
            RecipeFilter filter = blockIndex.getFilter();
            if (filter != null) {
                return filter.filter(recipeIds, Pair::value);
            }
            return null;
        }).orElse(recipeIds).forEach(entry -> {
            Identifier groupName = entry.key();
            if (recipeKeys.containsKey(groupName)) {
                recipes.computeIfAbsent(groupName, g -> Lists.newArrayList()).add(entry.value());
            }
        });

        Comparator<Identifier> recipeOrder = Comparator.comparing(recipeSortKeys::get, Comparator.nullsLast(RECIPE_ORDER));
        for (var entry : recipes.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                entry.getValue().sort(recipeOrder);
                this.recipes.put(entry.getKey(), entry.getValue());
                this.recipeKeys.put(entry.getKey(), recipeKeys.get(entry.getKey()));
            }
        }

        if (!this.recipeKeys.containsKey(selectedType)) {
            selectedType = null;
            selectedRecipeList = null;
            indexPage = 0;
        }

        if (!this.recipeKeys.keySet().isEmpty()) {
            if (selectedType == null) {
                selectedType = this.recipeKeys.keySet().iterator().next();
            }
        }

        if (selectedType != null) {
            selectedRecipeList = this.recipes.get(selectedType);
        }
    }

    @Nullable
    private static RecipeSortKey getRecipeSortKey(RecipeHolder<GunSmithTableRecipe> holder) {
        ItemStack output = holder.value().getOutput();
        String recipeId = holder.id().identifier().toString();
        if (output.getItem() instanceof IGun gun) {
            Identifier id = gun.getGunId(output);
            return TimelessAPI.getCommonGunIndex(id)
                    .map(index -> new RecipeSortKey(id.getNamespace(), index.getSort(), recipeId)).orElse(null);
        }
        if (output.getItem() instanceof IAmmo ammo) {
            Identifier id = ammo.getAmmoId(output);
            return TimelessAPI.getCommonAmmoIndex(id)
                    .map(index -> new RecipeSortKey(id.getNamespace(), index.getSort(), recipeId)).orElse(null);
        }
        if (output.getItem() instanceof IAttachment attachment) {
            Identifier id = attachment.getAttachmentId(output);
            return TimelessAPI.getCommonAttachmentIndex(id)
                    .map(index -> new RecipeSortKey(id.getNamespace(), index.getSort(), recipeId)).orElse(null);
        }
        if (output.getItem() instanceof IBlock block) {
            Identifier id = block.getBlockId(output);
            // Block indexes have no sort field; use recipe IDs within each namespace.
            return TimelessAPI.getCommonBlockIndex(id)
                    .map(index -> new RecipeSortKey(id.getNamespace(), 0, recipeId)).orElse(null);
        }
        return null;
    }

    private record RecipeSortKey(String namespace, int sort, String recipeId) {
    }

    private boolean isNameMatch(GunSmithTableRecipe recipe) {
        if (filterList != null && StringUtils.isNotBlank(filterList.getSearchText())) {
            String searchText = filterList.getSearchText().toLowerCase();
            Component name = recipe.getResult().getResult().getHoverName();
            return name.getString().toLowerCase().contains(searchText);
        }
        return true;
    }

    private boolean isSuitableForMainHand(GunSmithTableRecipe recipe) {
        if (filterList != null && filterList.isByHandSelected()) {
            ItemStack result = recipe.getResult().getResult();

            Minecraft minecraft = Minecraft.getInstance();
            ItemStack stack = minecraft.player != null ? minecraft.player.getMainHandItem() : ItemStack.EMPTY;
            if (stack.getItem() instanceof IGun igun) {
                if (result.getItem() instanceof IAmmo iAmmo) {
                    return iAmmo.isAmmoOfGun(stack, result);
                }
                if (result.getItem() instanceof IAttachment) {
                    return igun.allowAttachment(stack, result);
                }
                return false;
            }
            if (stack.getItem() instanceof IAttachment) {
                if (result.getItem() instanceof IGun iGun) {
                    return iGun.allowAttachment(result, stack);
                }
                return false;
            }
            if (stack.getItem() instanceof IAmmo iAmmo) {
                if (result.getItem() instanceof IGun) {
                    return iAmmo.isAmmoOfGun(result, stack);
                }
                return false;
            }
        }
        return true;
    }

    private boolean shouldFilterByMainHand() {
        Minecraft minecraft = Minecraft.getInstance();
        ItemStack stack = minecraft.player != null ? minecraft.player.getMainHandItem() : ItemStack.EMPTY;
        Item item = stack.getItem();
        return item instanceof IGun || item instanceof IAttachment || item instanceof IAmmo;
    }

    private void updateSelectedRecipeAfterFiltering() {
        if (selectedRecipeList == null || selectedRecipeList.isEmpty()) {
            this.selectedRecipe = null;
            this.playerIngredientCount = null;
            return;
        }
        boolean selectedRecipeExists = this.selectedRecipe != null && selectedRecipeList.contains(this.selectedRecipe.id().identifier());
        if (!selectedRecipeExists) {
            this.selectedRecipe = this.getSelectedRecipe(selectedRecipeList.get(0));
        }
        this.getPlayerIngredientCount(this.selectedRecipe);
    }

    private void applyRequestedRecipeSelection() {
        Identifier recipeId = this.menu.consumeRecipeSelection();
        if (recipeId == null || !this.menu.canSelectRecipe(recipeId)) {
            return;
        }
        RecipeHolder<GunSmithTableRecipe> recipe = this.getSelectedRecipe(recipeId);
        if (recipe == null) {
            return;
        }
        Identifier type = recipe.value().getTab();
        List<Identifier> recipeList = this.recipes.get(type);
        if (recipeList == null || !recipeList.contains(recipeId)) {
            // User filters can hide a valid recipe; table restrictions still apply in classifyRecipes.
            this.filterList.clearFilters();
            this.classifyRecipes();
            recipeList = this.recipes.get(type);
        }
        if (recipeList == null || !recipeList.contains(recipeId)) {
            return;
        }
        this.selectedType = type;
        this.selectedRecipeList = recipeList;
        this.selectedRecipe = recipe;
        this.typePage = new ArrayList<>(this.recipeKeys.keySet()).indexOf(type) / 7;
        this.indexPage = recipeList.indexOf(recipeId) / 6;
        this.filterEnabled = false;
    }

    public void setIndexPage(int indexPage) {
        this.indexPage = indexPage;
    }

    @Nullable
    private RecipeHolder<GunSmithTableRecipe> getSelectedRecipe(Identifier recipeId) {
        // M53: 客户端没有原版配方管理器，改走统一索引。
        return GunSmithTableRecipeIndex.getById(recipeId).orElse(null);
    }

    private void getPlayerIngredientCount(RecipeHolder<GunSmithTableRecipe> holder) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || holder == null) {
            return;
        }
        List<GunSmithTableIngredient> ingredients = holder.value().getInputs();
        int size = ingredients.size();
        this.playerIngredientCount = new Int2IntArrayMap(size);
        for (int i = 0; i < size; i++) {
            GunSmithTableIngredient ingredient = ingredients.get(i);
            Inventory inventory = player.getInventory();
            int count = 0;
            for (ItemStack stack : inventory.getNonEquipmentItems()) {
                if (!stack.isEmpty() && ingredient.getIngredient().test(stack)) {
                    count = count + stack.getCount();
                }
            }
            playerIngredientCount.put(i, count);
        }
    }

    public void updateIngredientCount() {
        if (this.selectedRecipe != null) {
            this.getPlayerIngredientCount(selectedRecipe);
        }
        this.init();
    }

    @Override
    public void init() {
        super.init();
        if (this.filterList == null) {
            this.filterList = new GunPackList(this.minecraft, 134, this.imageHeight, topPos, topPos+imageHeight+1, 15, recipes, this);
        }
        if (!this.autoByHandFilterApplied && RenderConfig.AUTO_SELECT_GUN_SMITH_TABLE_FILTER.get()) {
            this.filterList.setByHandSelected(this.shouldFilterByMainHand());
            this.autoByHandFilterApplied = true;
        }
        this.filterList.setSize(134, this.imageHeight);
        this.filterList.setPosition(leftPos, topPos);

        this.classifyRecipes();
        this.applyRequestedRecipeSelection();
        this.updateSelectedRecipeAfterFiltering();
        this.clearWidgets();

        this.addTypePageButtons();
        this.addTypeButtons();
        this.addIndexPageButtons();
        this.addIndexButtons();
        this.addRenderableWidget(new FlatColorButton(leftPos - 10, topPos, 9, 9, Component.literal("F"), b -> {
            this.filterEnabled = !this.filterEnabled;
            this.init();
        }).setTooltips("gui.tacz.gun_smith_table.filter"));
        if(this.filterEnabled) {
            this.addRenderableWidget(this.filterList);
        } else {
            this.addScaleButtons();
            this.addUrlButton();
        }
        this.addEmptyByHandFilterHint();
        if (this.emptyByHandFilterMessage.isEmpty()) {
            this.addCraftButton();
        }
    }

    private void addEmptyByHandFilterHint() {
        this.emptyByHandFilterMessage = List.of();
        if (!this.recipes.isEmpty() || !this.filterList.isByHandSelected() || !this.shouldFilterByMainHand()) {
            return;
        }
        this.emptyByHandFilterMessage = this.font.split(
                Component.translatable("gui.tacz.gun_smith_table.filter.hand.empty"), 184);
        int messageHeight = this.emptyByHandFilterMessage.size() * (this.font.lineHeight + 2);
        this.emptyByHandFilterMessageY = topPos + (this.imageHeight + 1 - messageHeight - 10 - 18) / 2;
        this.addRenderableWidget(new FlatColorButton(leftPos + 190, this.emptyByHandFilterMessageY + messageHeight + 10, 100, 18,
                Component.translatable("gui.tacz.gun_smith_table.filter.hand.clear"), b -> {
            this.filterList.setByHandSelected(false);
            this.typePage = 0;
            this.indexPage = 0;
            this.init();
        }));
    }

    private void addCraftButton() {
        boolean hasRecipe = this.selectedRecipe != null;
        ImageButton craftButton = this.addRenderableWidget(new ImageButton(leftPos + 289, topPos + 162, 48, 18, 138, 164, hasRecipe ? 18 : 0, TEXTURE, b -> {
            if (this.selectedRecipe != null && playerIngredientCount != null) {
                // 检查是否能合成，不能就不发包
                List<GunSmithTableIngredient> inputs = selectedRecipe.value().getInputs();
                int size = inputs.size();
                for (int i = 0; i < size; i++) {
                    if (i >= playerIngredientCount.size()) {
                        return;
                    }
                    int hasCount = playerIngredientCount.get(i);
                    int needCount = inputs.get(i).getCount();
                    boolean isCreative = Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative();
                    // 拥有数量小于需求数量，不发包
                    if (hasCount < needCount && !isCreative) {
                        return;
                    }
                }
                ClientPacketDistributor.sendToServer(new ClientMessageCraft(this.selectedRecipe.id().identifier(), this.menu.containerId));
            }
        }));
        craftButton.active = hasRecipe;
    }

    private void addUrlButton() {
        this.addRenderableWidget(new ImageButton(leftPos + 112, topPos + 164, 18, 18, 149, 211, 18, TEXTURE, b -> {
            if (this.selectedRecipe != null) {
                ItemStack output = selectedRecipe.value().getOutput();
                Item item = output.getItem();
                Identifier id;
                if (item instanceof IGun iGun) {
                    id = iGun.getGunId(output);
                } else if (item instanceof IAttachment iAttachment) {
                    id = iAttachment.getAttachmentId(output);
                } else if (item instanceof IAmmo iAmmo) {
                    id = iAmmo.getAmmoId(output);
                } else {
                    return;
                }

                PackInfo packInfo = ClientAssetsManager.INSTANCE.getPackInfo(id);
                if (packInfo == null) {
                    return;
                }
                String url = packInfo.getUrl();
                if (StringUtils.isNotBlank(url) && minecraft != null) {
                    // 26.3: Util.OS#openUri(String) 与 ConfirmLinkScreen(String) 均已删除，
                    // 改为 Blaze3D.openUri(URI) + ConfirmLinkScreen(BooleanConsumer, URI, boolean)。
                    URI uri = URI.create(url);
                    minecraft.gui.setScreen(new ConfirmLinkScreen(yes -> {
                        if (yes) {
                            Blaze3D.openUri(uri);
                        }
                        minecraft.gui.setScreen(this);
                    }, uri, false));
                }
            }
        }));
    }

    private void addIndexButtons() {
        if (selectedRecipeList == null || selectedRecipeList.isEmpty()) {
            return;
        }
        for (int i = 0; i < 6; i++) {
            int finalIndex = i + indexPage * 6;
            if (finalIndex >= selectedRecipeList.size()) {
                break;
            }
            int yOffset = topPos + 66 + 17 * i;
            Identifier recipeId = selectedRecipeList.get(finalIndex);
            RecipeHolder<GunSmithTableRecipe> holder = getSelectedRecipe(recipeId);
            if (holder == null) {
                continue;
            }
            ResultButton button = addRenderableWidget(new ResultButton(leftPos + 144, yOffset, holder.value().getOutput(), b -> {
                this.selectedRecipe = holder;
                this.getPlayerIngredientCount(this.selectedRecipe);
                this.init();
            }));
            if (this.selectedRecipe != null && holder.id().equals(this.selectedRecipe.id())) {
                button.setSelected(true);
            }
        }
    }

    private void addTypeButtons() {
        var list = Arrays.asList(recipeKeys.values().toArray(new TabConfig[0]));
        for (int i = 0; i < 7; i++) {
            int typeIndex = typePage * 7 + i;
            if (typeIndex >= recipes.size()) {
                return;
            }
            TabConfig tabConfig = list.get(typeIndex);
            Identifier type = tabConfig.id();
            int xOffset = leftPos + 157 + 24 * i;

            ItemStack icon = tabConfig.icon();

            TypeButton typeButton = new TypeButton(xOffset, topPos + 2, icon, b -> {
                this.selectedType = type;
                this.selectedRecipeList = recipes.get(type);
                this.indexPage = 0;
                this.selectedRecipe = getSelectedRecipe(this.selectedRecipeList.isEmpty() ? null : this.selectedRecipeList.get(0));
                this.getPlayerIngredientCount(this.selectedRecipe);
                this.init();
            });
            typeButton.setTooltip(Tooltip.create(tabConfig.getName(), tabConfig.getName()));
            if (this.selectedType.equals(type)) {
                typeButton.setSelected(true);
            }
            this.addRenderableWidget(typeButton);
        }
    }

    private void addIndexPageButtons() {
        if (this.selectedRecipeList == null || this.selectedRecipeList.isEmpty()) {
            return;
        }
        this.addRenderableWidget(new ImageButton(leftPos + 143, topPos + 56, 96, 6, 40, 166, 6, TEXTURE, b -> {
            if (this.indexPage > 0) {
                this.indexPage--;
                this.init();
            }
        }));
        this.addRenderableWidget(new ImageButton(leftPos + 143, topPos + 171, 96, 6, 40, 186, 6, TEXTURE, b -> {
            if (selectedRecipeList != null && !selectedRecipeList.isEmpty()) {
                int maxIndexPage = (selectedRecipeList.size() - 1) / 6;
                if (this.indexPage < maxIndexPage) {
                    this.indexPage++;
                    this.init();
                }
            }
        }));
    }

    private void addTypePageButtons() {
        if (this.recipes.isEmpty()) {
            return;
        }
        this.addRenderableWidget(new ImageButton(leftPos + 136, topPos + 4, 18, 20, 0, 162, 20, TEXTURE, b -> {
            if (this.typePage > 0) {
                this.typePage--;
                this.init();
            }
        }));
        this.addRenderableWidget(new ImageButton(leftPos + 327, topPos + 4, 18, 20, 20, 162, 20, TEXTURE, b -> {
            int maxIndexPage = (recipes.size() - 1) / 7;
            if (this.typePage < maxIndexPage) {
                this.typePage++;
                this.init();
            }
        }));
    }

    private void addScaleButtons() {
        this.addRenderableWidget(new ImageButton(leftPos + 5, topPos + 5, 10, 10, 188, 173, 10, TEXTURE, b -> {
            this.scale = Math.min(this.scale + 8, 90);
        }));
        this.addRenderableWidget(new ImageButton(leftPos + 17, topPos + 5, 10, 10, 200, 173, 10, TEXTURE, b -> {
            this.scale = Math.max(this.scale - 8, 8);
        }));
        this.addRenderableWidget(new ImageButton(leftPos + 29, topPos + 5, 10, 10, 212, 173, 10, TEXTURE, b -> {
            this.scale = 30;
        }));
    }

    @Override
    public boolean mouseScrolled(double pMouseX, double pMouseY, double pScrollX, double pScrollY) {
        if (selectedRecipeList != null && !selectedRecipeList.isEmpty()
                && pMouseX > leftPos + 143 && pMouseX < leftPos + 143 + 94 && pMouseY > topPos + 66 && pMouseY < topPos + 66 + 85) {
            if (pScrollY > 0) {
                this.indexPage = Math.max(0, this.indexPage - 1);
            } else {
                int maxIndexPage = (selectedRecipeList.size() - 1) / 6;
                this.indexPage = Math.min(maxIndexPage, this.indexPage + 1);
            }
            this.init();
            return true;
        }
        return super.mouseScrolled(pMouseX, pMouseY, pScrollX, pScrollY);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        drawModCenteredString(graphics, font, Component.translatable("gui.tacz.gun_smith_table.preview"), leftPos + 108, topPos + 5, ARGB.opaque(0x555555));
        // 预览必须先画：没有配方时下面会进入「按手持过滤为空」的提示分支并直接 return。
        if (devPreviewStack != null && this.selectedRecipe == null) {
            this.renderLeftModel(graphics, devPreviewStack);
        }
        if (!this.emptyByHandFilterMessage.isEmpty()) {
            int hintY = this.emptyByHandFilterMessageY;
            for (FormattedCharSequence line : this.emptyByHandFilterMessage) {
                graphics.text(font, line, leftPos + 240 - font.width(line) / 2, hintY, ARGB.opaque(0x444444), false);
                hintY += font.lineHeight + 2;
            }
            return;
        }
        if (selectedType != null) {
            var config = recipeKeys.get(selectedType);
            if (config != null) {
                graphics.text(font, config.getName(), leftPos + 150, topPos + 32, ARGB.opaque(0x555555), false);
            }
        }
        graphics.text(font, Component.translatable("gui.tacz.gun_smith_table.ingredient"), leftPos + 254, topPos + 50, ARGB.opaque(0x555555), false);
        drawModCenteredString(graphics, font, Component.translatable("gui.tacz.gun_smith_table.craft"), leftPos + 312, topPos + 167, this.selectedRecipe != null ? ARGB.opaque(0xFFFFFF) : ARGB.opaque(0x888888));
        if (!this.filterEnabled && this.selectedRecipe != null) {
            this.renderLeftModel(graphics, this.selectedRecipe.value());
            this.renderPackInfo(graphics, this.selectedRecipe);
            graphics.text(font, Component.translatable("gui.tacz.gun_smith_table.count", this.selectedRecipe.value().getResult().getResult().getCount()), leftPos + 254, topPos + 140, ARGB.opaque(0x555555), false);
        }
        if (selectedRecipeList != null && !selectedRecipeList.isEmpty()) {
            renderIngredient(graphics);
        }
        this.renderables.stream().filter(w -> w instanceof ResultButton)
                .forEach(w -> ((ResultButton) w).renderTooltips(stack -> graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY)));
        this.renderIngredientTooltip(graphics, mouseX, mouseY);
    }

    private void renderPackInfo(GuiGraphicsExtractor gui, RecipeHolder<GunSmithTableRecipe> holder) {
        ItemStack output = holder.value().getOutput();
        Item item = output.getItem();
        Identifier id;
        if (item instanceof IGun iGun) {
            id = iGun.getGunId(output);
        } else if (item instanceof IAttachment iAttachment) {
            id = iAttachment.getAttachmentId(output);
        } else if (item instanceof IAmmo iAmmo) {
            id = iAmmo.getAmmoId(output);
        } else {
            return;
        }

        PackInfo packInfo = ClientAssetsManager.INSTANCE.getPackInfo(id);
        Matrix3x2fStack poseStack = gui.pose();
        if (packInfo != null) {
            poseStack.pushMatrix();
            poseStack.scale(0.75f, 0.75f);
            Component nameText = Component.translatable(packInfo.getName());
            gui.text(font, nameText, (int) ((leftPos + 6) / 0.75f), (int) ((topPos + 122) / 0.75f), ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);
            poseStack.popMatrix();

            poseStack.pushMatrix();
            poseStack.scale(0.5f, 0.5f);

            int offsetX = (leftPos + 6) * 2;
            int offsetY = (topPos + 123) * 2;
            int nameWidth = font.width(nameText);
            Component ver = Component.literal("v" + packInfo.getVersion()).withStyle(ChatFormatting.UNDERLINE);
            gui.text(font, ver, (int) (offsetX + nameWidth * 0.75f / 0.5f + 5), offsetY, ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);
            offsetY += 14;

            String descKey = packInfo.getDescription();
            if (StringUtils.isNoneBlank(descKey)) {
                Component desc = Component.translatable(descKey);
                List<FormattedCharSequence> split = font.split(desc, 245);
                for (FormattedCharSequence charSequence : split) {
                    gui.text(font, charSequence, offsetX, offsetY, ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);
                    offsetY += font.lineHeight;
                }
                offsetY += 3;
            }

            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.license")
                            .append(Component.literal(packInfo.getLicense()).withStyle(ChatFormatting.DARK_GRAY)),
                    offsetX, offsetY, ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);
            offsetY += 12;

            List<String> authors = packInfo.getAuthors();
            if (!authors.isEmpty()) {
                gui.text(font, Component.translatable("gui.tacz.gun_smith_table.authors")
                                .append(Component.literal(StringUtils.join(authors, ", ")).withStyle(ChatFormatting.DARK_GRAY)),
                        offsetX, offsetY, ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);
                offsetY += 12;
            }

            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.date")
                            .append(Component.literal(packInfo.getDate()).withStyle(ChatFormatting.DARK_GRAY)),
                    offsetX, offsetY, ARGB.opaque(TextColor.DARK_GRAY.getValue()), false);

            poseStack.popMatrix();
        } else {
            Identifier recipeId = holder.id().identifier();
            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.error").withStyle(ChatFormatting.DARK_RED), leftPos + 6, topPos + 122, ARGB.opaque(0xAF0000), false);
            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.error.id", recipeId.toString()).withStyle(ChatFormatting.DARK_RED), leftPos + 6, topPos + 134, ARGB.opaque(0xFFFFFF), false);
            PackInfo errorPackInfo = ClientAssetsManager.INSTANCE.getPackInfo(id);
            if (errorPackInfo != null) {
                gui.text(font, Component.translatable(errorPackInfo.getName()).withStyle(ChatFormatting.DARK_RED), leftPos + 6, topPos + 146, ARGB.opaque(0xAF0000), false);
            }
        }
    }

    private void renderIngredient(GuiGraphicsExtractor gui) {
        if (this.selectedRecipe == null) {
            return;
        }
        List<GunSmithTableIngredient> inputs = this.selectedRecipe.value().getInputs();
        for (int i = 0; i < 6; i++) {
            for (int j = 0; j < 2; j++) {
                int index = i * 2 + j;
                if (index >= inputs.size()) {
                    return;
                }
                int offsetX = leftPos + 254 + 45 * j;
                int offsetY = topPos + 62 + 17 * i;

                GunSmithTableIngredient smithTableIngredient = inputs.get(index);
                Ingredient ingredient = smithTableIngredient.getIngredient();

                ItemStack[] items = ingredient.items().map(ItemStack::new).toArray(ItemStack[]::new);
                int itemIndex = ((int) (GunTime.nowMillis() / 1_000)) % items.length;
                ItemStack item = items[itemIndex];

                gui.fakeItem(item, offsetX, offsetY);

                Matrix3x2fStack poseStack = gui.pose();
                poseStack.pushMatrix();

                // M20: Matrix3x2fStack is 2D - the old z=200 offset that lifted the
                // item-count text above the item cannot be expressed. z-order now
                // depends on submission order; re-evaluate with runClient.
                poseStack.scale(0.5f, 0.5f);
                int count = smithTableIngredient.getCount();
                if (Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative()){
                    gui.text(font, String.format("%d/∞", count), (offsetX + 17) * 2, (offsetY + 10) * 2, ARGB.opaque(0xFFFFFF), false);
                } else {
                    int hasCount = 0;
                    if (playerIngredientCount != null && index < playerIngredientCount.size()) {
                        hasCount = playerIngredientCount.get(index);
                    }
                    int color = count <= hasCount ? ARGB.opaque(0xFFFFFF) : ARGB.opaque(0xFF0000);
                    gui.text(font, String.format("%d/%d", count, hasCount), (offsetX + 17) * 2, (offsetY + 10) * 2, color, false);
                }


                poseStack.popMatrix();
            }
        }
    }

    private void renderIngredientTooltip(GuiGraphicsExtractor gui, int mouseX, int mouseY) {
        if (this.selectedRecipe == null) {
            return;
        }
        List<GunSmithTableIngredient> inputs = this.selectedRecipe.value().getInputs();
        for (int i = 0; i < 6; i++) {
            for (int j = 0; j < 2; j++) {
                int index = i * 2 + j;
                if (index >= inputs.size()) {
                    return;
                }
                int offsetX = leftPos + 254 + 45 * j;
                int offsetY = topPos + 62 + 17 * i;
                if (mouseX < offsetX || mouseX >= offsetX + 16 || mouseY < offsetY || mouseY >= offsetY + 16) {
                    continue;
                }

                ItemStack[] items = inputs.get(index).getIngredient().items().map(ItemStack::new).toArray(ItemStack[]::new);
                if (items.length == 0) {
                    return;
                }
                int itemIndex = ((int) (GunTime.nowMillis() / 1_000)) % items.length;
                ItemStack item = items[itemIndex];
                if (!item.isEmpty()) {
                    gui.setComponentTooltipForNextFrame(font, getIngredientTooltip(item), mouseX, mouseY, item);
                }
                return;
            }
        }
    }

    private List<Component> getIngredientTooltip(ItemStack item) {
        LocalPlayer player = Minecraft.getInstance().player;
        TooltipFlag tooltipFlag = Minecraft.getInstance().options.advancedItemTooltips ? TooltipFlag.Default.ADVANCED : TooltipFlag.Default.NORMAL;
        List<Component> tooltip = new ArrayList<>(item.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(player.level()), player, tooltipFlag));
        for (CreativeModeTab tab : CreativeModeTabRegistry.getSortedCreativeModeTabs()) {
            if (!tab.hasSearchBar() && tab.contains(item)) {
                tooltip.add(Math.min(1, tooltip.size()), tab.getDisplayName().copy().withStyle(ChatFormatting.BLUE));
                break;
            }
        }
        return tooltip;
    }

    /**
     * 工作台左侧的「成品预览」。
     *
     * <p>旧实现是「{@code RenderSystem.enableScissor} + {@code getModelViewStack} 手工压矩阵 +
     * {@code Lighting.setupForFlatItems} + {@code ItemRenderer#renderStatic}」，让枪械模型原地旋转。
     * 26.3 把上述 API 全部删除：GUI 走两阶段渲染，{@code GuiGraphicsExtractor} 只提供
     * {@code item(...)} / {@code fakeItem(...)}（内部解析成 {@code ItemStackRenderState} 并交给
     * {@code GuiRenderState}），**没有**「提交任意 PoseStack 自定义几何」的入口。
     *
     * <p>M104 之前这里退化为 2D 物品图标；现在改走 26.3 的 PiP 通道
     * （{@code PictureInPictureRenderState} + NeoForge {@code RegisterPictureInPictureRenderersEvent}），
     * 由 {@link com.tacz.guns.client.renderer.other.GunPreviewRenderer} 在离屏纹理里渲染，
     * 旋转与 1.20.1 保持一致（X 俯角 15°、Y 轴 8 秒一圈）。
     */
    private void renderLeftModel(GuiGraphicsExtractor gui, GunSmithTableRecipe recipe) {
        this.renderLeftModel(gui, recipe.getOutput());
    }

    /**
     * M104：工作台 3D 旋转预览。
     *
     * <p>26.3 没有「在 GUI 里提交任意 PoseStack 几何」的入口，普通 {@code item()} 会走
     * 2D 图集且 context 写死 GUI（M85）。这里改用 PiP 通道：提交一个
     * {@link GunPreviewRenderState}，由 {@code GunPreviewRenderer} 在离屏纹理里摆姿势渲染。
     * 旋转参数直接沿用 1.20.1 的取值（X 俯角 15°、Y 轴 8 秒一圈、缩放取 {@code this.scale}），
     * 让两个版本观感一致；因此不需要额外的鼠标拖拽状态。
     */
    private void renderLeftModel(GuiGraphicsExtractor gui, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        if (Boolean.getBoolean("tacz.dev.workbenchPreview") && devSubmitLogs++ < 3) {
            com.tacz.guns.GunMod.LOGGER.info("[M104] submit preview state: stack={}, scale={}, recipe={}",
                    stack, this.scale, this.selectedRecipe != null);
        }
        float rotationPeriod = 8f;
        int startX = leftPos + 3;
        int startY = topPos + 16;
        int width = 128;
        int height = 99;
        float rotPitch = 15f;
        long periodMillis = (long) (rotationPeriod * 1000);
        float rot = (GunTime.nowMillis() % periodMillis) * (360f / periodMillis);
        float zoom = this.scale;
        String devZoom = System.getProperty("tacz.dev.previewZoom");
        if (devZoom != null) {
            try {
                zoom = Float.parseFloat(devZoom);
            } catch (NumberFormatException ignored) {
                // dev 参数写错就退回界面上的缩放值
            }
        }
        GunPreviewRenderState state = new GunPreviewRenderState(stack, rot, rotPitch,
                startX, startY, startX + width, startY + height, zoom, null);
        ((GuiGraphicsExtractorAccessor) (Object) gui).tacz$getGuiRenderState().addPicturesInPictureState(state);
        if (Boolean.getBoolean("tacz.dev.workbenchPreview") && devSubmitLogs <= 3) {
            com.tacz.guns.GunMod.LOGGER.info("[M104] pip state added: bounds={}", state.bounds());
        }
    }

    @Override
    protected void extractLabels(@NotNull GuiGraphicsExtractor gui, int mouseX, int mouseY) {
    }

    @Override
    public void extractBackground(@NotNull GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        gui.blit(RenderPipelines.GUI_TEXTURED, SIDE, leftPos, topPos, 0, 0, 134, 187, 256, 256);
        if (!this.emptyByHandFilterMessage.isEmpty()) {
            // Reuse the ingredient panel's frame as one panel without interior dividers.
            com.tacz.guns.client.gui.components.GuiTextureHelper.blitNineSliced(gui, TEXTURE, leftPos + 136, topPos, 208, this.imageHeight + 1, 4, 96, 107, 112, 19);
        } else {
            gui.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos + 136, topPos + 27, 0, 0, 208, 160, 256, 256);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
