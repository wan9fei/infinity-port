package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.Routes;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.jhjack.gameplay.speedrun.SpeedWire.Tile;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

/** Server snapshots contain item and mob keys. Resolve names and icons in the client's language. */
public final class SpeedText {
    private SpeedText() {}

    static ItemStack stack(String key) {
        if (key.isEmpty() || key.startsWith("^")) return ItemStack.EMPTY;
        if (key.startsWith("!")) key = key.substring(1) + "_spawn_egg";
        int split = key.indexOf('#');
        String base = split < 0 ? key : key.substring(0, split);
        if (base.startsWith("$")) base = Routes.toolItem(base);
        var id = Identifier.tryParse(base);
        if (id == null) return ItemStack.EMPTY;
        var item = BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
        if (item == Items.AIR) return ItemStack.EMPTY;
        var level = Minecraft.getInstance().level;
        if (split >= 0 && (base.endsWith("potion") || base.equals("tipped_arrow")) && level != null) {
            var potionId = Identifier.tryParse(key.substring(split + 1));
            if (potionId != null) {
                var potion = level.registryAccess().lookupOrThrow(Registries.POTION).get(potionId);
                if (potion.isPresent()) return PotionContents.createItemStack(item, potion.get());
            }
        }
        return item.getDefaultInstance();
    }

    public static String name(String key) {
        if (key.isBlank()) return "";
        if (key.startsWith("^")) return "进度目标";
        if (key.equals("$pair_phantom")) return "两只幻翼";
        if (key.startsWith("$pair_")) return "两只成年" + name("!" + key.substring(6));
        if (key.startsWith("!")) {
            var id = Identifier.tryParse(key.substring(1));
            if (id == null) return "生物";
            return BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                    .map(type -> type.getDescription().getString()).orElse("生物");
        }
        if (key.startsWith("$plain") && key.length() == 7)
            return "非精准采集" + name("$pick" + key.charAt(6));
        if (key.startsWith("$silk") && key.length() > 5)
            return "精准采集" + name("$pick" + key.charAt(5));
        return switch (key) {
            case "$planks" -> "任意木板";
            case "$log" -> "任意原木";
            case "$plain" -> "不带精准采集的镐";
            case "$fresh" -> "可附魔的新镐";
            case "$silk" -> "精准采集工具";
            case "$shear_or_silk" -> "剪刀或精准采集";
            case "$fuel" -> "燃料";
            case "$axe" -> "斧";
            case "$hoe" -> "锄";
            case "$shovel" -> "锹";
            case "$xp" -> "经验等级";
            case "$baby_zombie" -> "幼年僵尸";
            case "$baby_animal" -> "幼年动物";
            case "$jockey" -> "蜘蛛骑士";
            case "$disguise" -> "对应头颅的生物";
            case "$enchantable" -> "可附魔物品";
            case "$damageable" -> "有耐久的物品";
            case "$named_tag" -> "命名为 Slenderman 的命名牌";
            case "$piercing" -> "穿透弩";
            case "$plain_crossbow" -> "可附魔穿透的弩";
            case "$piercing_book" -> "穿透附魔书";
            case "$charged_arrow" -> "装好箭的弩";
            case "$charged_poison" -> "装有剧毒之箭的弩";
            case "$charged_piercing" -> "装好箭的穿透弩";
            case "$active_conduit" -> "激活的潮涌核心";
            case "tipped_arrow#poison" -> "剧毒之箭";
            case Routes.SILK_BOOK -> "精准采集附魔书";
            case "bee_nest#full" -> "满蜜蜂巢";
            default -> {
                var icon = stack(key);
                if (!icon.isEmpty()) yield icon.getHoverName().getString();
                var id = Identifier.tryParse(key);
                if (id != null) {
                    var block = BuiltInRegistries.BLOCK.getOptional(id);
                    if (block.isPresent()) yield block.get().getName().getString();
                }
                yield "所需材料";
            }
        };
    }

    static String label(Tile tile) { return tile.title().isBlank() ? name(tile.icon()) : tile.title(); }

    public static String label(Frame frame) {
        if (frame.current() == null) return "";
        if (frame.current().slot() == 0) return frame.title().isBlank() ? "开局工具" : frame.title();
        return frame.title().isBlank() ? name(frame.current().target()) : frame.title();
    }

    public static String heading(Frame frame) {
        String slot = frame.current() == null || frame.current().slot() == 0 ? "" : " #" + frame.current().slot();
        return (frame.focus() == 0 ? "速通 · 自动" : "速通 · 锁定") + slot;
    }

    public static String describe(Step s, String title) {
        String source = s.subject().startsWith("^") ? title : name(s.subject());
        String product = name(s.product());
        String n = s.count() > 1 ? " ×" + s.count() : "";
        return switch (s.action()) {
            case COLLECT -> switch (s.subject()) {
                case "potatoes", "carrots", "wheat", "beetroots" -> "收获" + product;
                default -> "收集" + source + n;
            };
            case PICK_UP -> "拾取" + source + n + (s.target().equals(s.product()) || s.target().isEmpty()
                    || s.target().startsWith("^") || s.target().startsWith("!") ? "" : " → " + name(s.target()));
            case MINE -> "挖掘" + source + n;
            case CRAFT -> "合成" + product + n;
            case TAKE -> (s.located() && s.subject().endsWith("shulker_box") ? "从附近" : "从")
                    + source + "取出" + product + n;
            case SMELTING -> source + "正在烧炼" + product + n;
            case REFUEL -> "给" + source + "添加燃料 · " + product;
            case COOK -> "烧炼" + source + " → " + product + n;
            case CUT -> "切石制作" + product + n;
            case SMITH -> "锻造" + product + n;
            case BREW -> "酿造" + product + n;
            case GROW -> Routes.TALL_FLOWERS.contains(s.subject())
                    ? (s.located() ? "用骨粉繁殖" : "种下并用骨粉繁殖") + source
                    : s.subject().equals("moss_block") || s.subject().equals("pale_moss_block")
                    ? (s.located() ? "骨粉催熟" : "放置并催熟") + source + " → " + product
                    : "用骨粉催熟" + source;
            case STRIP -> "用斧给" + source + "去皮";
            case WAX -> "用蜜脾给" + source + "涂蜡";
            case SCRAPE -> "用斧刮除" + source + (s.subject().startsWith("waxed_") ? "的蜡" : "的氧化层");
            case SHEAR -> "用剪刀剪取" + source + " → " + product;
            case FILL -> "从" + source + "获取" + product;
            case USE -> s.station().equals("dirt") ? "在标记方块上放置泥土"
                    : s.subject().equals("farmland") ? "在耕地上种下" + product
                    : s.product().equals("farmland") ? "用锄将" + source + "变为耕地"
                    : s.subject().equals("experience_bottle") ? "使用附魔之瓶补充经验"
                    : s.product().equals("flint") ? "反复挖掘沙砾获取燧石"
                    : s.product().equals("dirt") ? "用锄翻动" + source : "用水瓶浇" + source;
            case ENCHANT -> s.product().equals("$piercing") ? "用铁砧给弩附魔穿透"
                    : s.station().equals("anvil") ? "铁砧附魔精准采集 · " + s.count() + " 级" : "尝试附魔精准采集";
            case KILL -> "击杀" + source + n;
            case HUNT -> "击杀" + source + "可能掉落" + product;
            case PROGRESS -> progress(s, title);
            case VISIT -> "前往" + source.replaceFirst("^找到", "");
            case PREPARE -> s.subject().equals("$xp") ? "准备 " + s.count() + " 级经验"
                    : s.station().equals("$fresh") ? "准备未附魔的" + source
                    : s.station().equals("$plain") ? "准备不带精准采集的镐"
                    : s.station().equals("furnace") || s.station().equals("blast_furnace") || s.station().equals("smoker")
                    ? "准备烧炼" + source + " → " + product : "备好" + source + " → " + product;
            case FIND -> s.subject().equals("$xp") ? "获取经验等级"
                    : s.subject().equals("$piercing_book") ? "寻找穿透附魔书或穿透弩"
                    : s.subject().equals("!bogged") && s.product().equals("tipped_arrow#poison")
                    ? "寻找" + source + "，击杀可能掉落" + product
                    : s.subject().startsWith("^") ? source : "寻找" + source + n;
            case EXPLORE -> "留意" + source + n;
        };
    }

    private static String progress(Step s, String title) {
        if (s.target().endsWith("/shoot_arrow")) return "用弓或弩射中生物";
        if (s.target().endsWith("/two_birds_one_arrow")) return "用穿透弩一箭射杀两只幻翼";
        if (s.target().endsWith("/whos_the_pillager_now")) return "用弩射杀掠夺者";
        if (s.target().endsWith("/slenderman")) return s.subject().equals("anvil")
                ? "用铁砧将命名牌改为 Slenderman" : "击杀名为 Slenderman 的末影人";
        if (s.target().endsWith("/trade")) return "查看报价并完成交易";
        if (s.target().endsWith("/distract_piglin")) return "脱下金甲再给成年猪灵金制品";
        if (s.target().endsWith("/silk_touch_nest")) return "用精准采集挖下住有 3 只蜜蜂的蜂巢";
        if (s.target().endsWith("/enchant_item")) return "用附魔台附魔一件物品";
        if (s.target().endsWith("/moskstraumen")) return s.subject().equals("$active_conduit")
                ? "在潮涌核心附近入水" : "在水中用至少 16 块框架方块激活潮涌核心";
        return title.isBlank() ? "尝试完成进度目标" : title;
    }

    public static String distance(Step s) {
        var player = Minecraft.getInstance().player;
        if (!s.located() || player == null) return "";
        long d = Math.round(Math.sqrt(player.distanceToSqr(s.x() + 0.5, s.y() + 0.5, s.z() + 0.5)));
        return d + " 格";
    }

    public static String position(Step s) { return s.x() + "  " + s.y() + "  " + s.z(); }

    public static String detail(Step s) {
        // A placed box is already usable. A capability in station (e.g. the
        // minimum pick tier) describes the contents, not a tool for opening it.
        if (s.action() == Routes.Action.TAKE && s.subject().endsWith("shulker_box"))
            return s.located() ? position(s) + " · 打开附近潜影盒" : "放置潜影盒并取出材料";
        if (s.action() == Routes.Action.PROGRESS)
            return s.located() ? position(s) + " · " + name(s.subject()) : "按卡面条件尝试";
        String tool = name(s.station());
        if (s.located()) return position(s) + (tool.isEmpty() ? "" : " · " + tool);
        return switch (s.action()) {
            case GROW -> s.subject().equals(s.product()) ? "先种下花，再使用骨粉" : "上方留空，再用骨粉 · 概率获得";
            case CRAFT -> tool.isBlank() ? "背包合成" : "先放置" + tool;
            case COOK, CUT, SMITH, ENCHANT, BREW -> "先放置" + tool;
            case STRIP, WAX, SCRAPE -> "先放置" + name(s.subject());
            case TAKE -> "从收纳袋取出材料";
            case EXPLORE -> "本维度地形候选 · 未定位";
            case FIND -> "附近尚未发现可直接获取的来源";
            case PREPARE -> tool.isBlank() ? "还缺少材料" : "需要" + tool + (tool.endsWith("炉") ? "和燃料" : "");
            default -> tool;
        };
    }

    static String icon(Step s) {
        return switch (s.action()) {
            case MINE, COLLECT, PICK_UP, KILL, HUNT, PROGRESS, PREPARE, FIND, EXPLORE -> s.subject();
            default -> s.product();
        };
    }
}
