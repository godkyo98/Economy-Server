package kyoeconomy.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kyoeconomy.KyoEconomy;
import kyoeconomy.audit.KyoEconomyAuditLog;
import kyoeconomy.data.ShopItem;
import kyoeconomy.lang.KyoLang;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public class ShopConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("kyoeconomy");
    private static final Path SHOP_FILE = CONFIG_DIR.resolve("shop.json");
    private static final Path MARKET_STATE_FILE = CONFIG_DIR.resolve("market_state.json");
    private static final Object IO_LOCK = new Object();

    private static final List<String> CATEGORY_ORDER = List.of(
            "blocks", "food", "materials", "equipment", "mob_drops", "special"
    );

    private static final Set<String> VALID_CATEGORIES = Set.of(
            "blocks", "food", "materials", "equipment", "mob_drops", "special"
    );

    public static final List<ShopItem> SHOP_ITEMS = new ArrayList<>();

    // Mốc chốt phiên sóng chứng khoán cố định vào 22:00 hàng ngày theo giờ thực tế
    private static final LocalTime DAILY_WAVE_TIME = LocalTime.of(22, 0);
    private static final int MARKET_STATE_SAVE_INTERVAL_SECONDS = 30;
    private static volatile LocalDate lastDailyRollDate = null;
    private static volatile boolean marketStateDirty = false;
    private static int tickCounter = 0;
    private static int saveCheckCounter = 0;

    private static String normalizeCategory(String raw) {
        if (raw == null || raw.isBlank()) return "special";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return VALID_CATEGORIES.contains(lower) ? lower : "special";
    }

    private static void markMarketStateDirty() {
        marketStateDirty = true;
    }

    /**
     * Chỉ ghi market_state.json xuống đĩa nếu có thay đổi chưa lưu (dùng cho tick định kỳ & SERVER_STOPPING).
     */
    public static void flushMarketStateIfDirty() {
        if (!marketStateDirty) return;
        saveMarketState();
    }

    public static void tick(MinecraftServer server) {
        if (++tickCounter < 20) return; // Kiểm tra mỗi 1 giây (20 ticks)
        tickCounter = 0;

        if (SHOP_ITEMS.isEmpty()) {
            flushMarketStateIfDirty();
            return;
        }

        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        LocalDate today = now.toLocalDate();

        if (lastDailyRollDate == null) {
            lastDailyRollDate = now.toLocalTime().isBefore(DAILY_WAVE_TIME)
                    ? today.minusDays(1)
                    : today;
            markMarketStateDirty();
            flushMarketStateIfDirty();
            return;
        }

        if (!today.equals(lastDailyRollDate) && !now.toLocalTime().isBefore(DAILY_WAVE_TIME)) {
            lastDailyRollDate = today;
            forceRollAllPrices(server);
            saveCheckCounter = 0;
            return;
        }

        if (++saveCheckCounter >= MARKET_STATE_SAVE_INTERVAL_SECONDS) {
            saveCheckCounter = 0;
            flushMarketStateIfDirty();
        }
    }

    public static void recordTradeBuy(Item item, int count) {
        if (item == null || count <= 0) return;
        for (ShopItem shopItem : SHOP_ITEMS) {
            if (shopItem.item == item) {
                shopItem.recordBuy(count);
                if (shopItem.isDynamic()) {
                    markMarketStateDirty();
                }
                break;
            }
        }
    }

    public static void recordTradeSell(Item item, int count) {
        if (item == null || count <= 0) return;
        for (ShopItem shopItem : SHOP_ITEMS) {
            if (shopItem.item == item) {
                shopItem.recordSell(count);
                if (shopItem.isDynamic()) {
                    markMarketStateDirty();
                }
                break;
            }
        }
    }

    public static void forceRollAllPrices(MinecraftServer server) {
        for (ShopItem item : SHOP_ITEMS) {
            item.rollNewPrice();
        }
        saveMarketState();

        List<ShopItem> dynamicItems = SHOP_ITEMS.stream().filter(ShopItem::isDynamic).toList();
        ShopItem topUp = dynamicItems.stream().max(Comparator.comparingDouble(ShopItem::getTrendPercent)).orElse(null);
        ShopItem topDown = dynamicItems.stream().min(Comparator.comparingDouble(ShopItem::getTrendPercent)).orElse(null);

        String upInfo = topUp != null ? String.format(Locale.ROOT, "%s(%.2f%%)", topUp.id, topUp.getTrendPercent()) : "none";
        String downInfo = topDown != null ? String.format(Locale.ROOT, "%s(%.2f%%)", topDown.id, topDown.getTrendPercent()) : "none";
        KyoEconomyAuditLog.logMarket(
                "MARKET_ROLL",
                "dynamic_items=" + dynamicItems.size() + " top_up=" + upInfo + " top_down=" + downInfo
        );

        if (server != null) {
            int rumorVariant = ThreadLocalRandom.current().nextInt(1, 4);

            for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
                Component prefix = Component.literal(KyoLang.tr(recipient, "shop.broadcast.prefix"))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);

                if (topUp != null && topDown != null && topUp != topDown) {
                    Component body = KyoLang.formatComponents(
                            recipient, "shop.broadcast.market_rumor." + rumorVariant,
                            Map.of(
                                    "{top_up}", new ItemStack(topUp.item).getHoverName().copy().withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                                    "{top_down}", new ItemStack(topDown.item).getHoverName().copy().withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                            )
                    ).withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC);

                    recipient.sendSystemMessage(Component.empty().append(prefix).append(body));
                } else if (topUp != null) {
                    Component body = KyoLang.formatComponents(
                            recipient, "shop.broadcast.market_rumor_single",
                            Map.of(
                                    "{item}", new ItemStack(topUp.item).getHoverName().copy().withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                            )
                    ).withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC);

                    recipient.sendSystemMessage(Component.empty().append(prefix).append(body));
                } else {
                    recipient.sendSystemMessage(Component.empty()
                            .append(prefix)
                            .append(Component.literal(KyoLang.tr(recipient, "shop.broadcast.price_fluctuation")).withStyle(ChatFormatting.YELLOW)));
                }
            }
        }
    }

    public static void loadShop() {
        synchronized (IO_LOCK) {
            if (!Files.exists(SHOP_FILE)) {
                createDefaultConfig();
            }

            List<ShopItem> loadedItems = new ArrayList<>();
            try (BufferedReader reader = Files.newBufferedReader(SHOP_FILE, StandardCharsets.UTF_8)) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (parsed == null || !parsed.isJsonObject()) {
                    throw new IllegalStateException("shop.json phải là JSON object ở cấp gốc");
                }
                JsonObject jsonObject = parsed.getAsJsonObject();
                if (jsonObject.has("items") && jsonObject.get("items").isJsonArray()) {
                    JsonArray itemsArray = jsonObject.getAsJsonArray("items");
                    for (int i = 0; i < itemsArray.size(); i++) {
                        JsonElement el = itemsArray.get(i);
                        if (el == null || !el.isJsonObject()) continue;
                        ShopItem loadedItem = parseShopItemFromJson(el.getAsJsonObject(), i);
                        if (loadedItem != null) {
                            loadedItems.add(loadedItem);
                        }
                    }
                }
            } catch (Exception e) {
                KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi đọc file shop.json! Giữ nguyên danh sách shop hiện tại.", e);
                KyoEconomyAuditLog.logMarket("SHOP_LOAD_ERROR", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                return;
            }

            SHOP_ITEMS.clear();
            SHOP_ITEMS.addAll(loadedItems);

            // Khôi phục trạng thái cung cầu, sóng chứng khoán và giá khóa từ market_state.json
            loadMarketState();

            KyoEconomy.LOGGER.info("[KyoEconomy] Đã tải thành công {} vật phẩm vào Cửa hàng!", SHOP_ITEMS.size());
        }
    }

    private static ShopItem parseShopItemFromJson(JsonObject itemObj, int fallbackSlot) {
        if (!itemObj.has("item_id") || itemObj.get("item_id").isJsonNull() || !itemObj.get("item_id").isJsonPrimitive()) {
            return null;
        }
        String itemIdStr = itemObj.get("item_id").getAsString();
        Identifier resourceLocation = Identifier.tryParse(itemIdStr);

        Item item = Items.AIR;
        if (resourceLocation != null) {
            var opt = BuiltInRegistries.ITEM.get(resourceLocation);
            if (opt.isPresent()) {
                item = opt.get().value();
            }
        }
        if (item == Items.AIR) return null;

        String defaultItemName = new ItemStack(item).getHoverName().getString();
        String name = (itemObj.has("name") && !itemObj.get("name").isJsonNull() && itemObj.get("name").isJsonPrimitive())
                ? itemObj.get("name").getAsString()
                : defaultItemName;
        long minPrice = parsePriceHao(itemObj, "min_price");
        long maxPrice = parsePriceHao(itemObj, "max_price");
        long fixedPrice = parsePriceHao(itemObj, "price");

        if (fixedPrice <= 0L && minPrice > 0L && maxPrice > 0L && maxPrice < minPrice) {
            KyoEconomy.LOGGER.warn("[KyoEconomy] Phát hiện min_price > max_price cho {}, tự động hoán đổi.", resourceLocation);
            long tmp = minPrice;
            minPrice = maxPrice;
            maxPrice = tmp;
        }

        int slot = (int) readLong(itemObj, "slot", fallbackSlot);
        String rawCat = (itemObj.has("category") && !itemObj.get("category").isJsonNull() && itemObj.get("category").isJsonPrimitive())
                ? itemObj.get("category").getAsString()
                : "special";
        String category = normalizeCategory(rawCat);

        return new ShopItem(resourceLocation.toString(), item, name, fixedPrice, minPrice, maxPrice, slot, category);
    }

    private static long parsePriceHao(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return 0L;
        }
        try {
            double val = obj.get(key).getAsDouble();
            if (!Double.isFinite(val) || val <= 0.0) {
                return 0L;
            }
            return BigDecimal.valueOf(val)
                    .movePointRight(3)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (Exception e) {
            return 0L;
        }
    }

    private static double readFiniteDouble(JsonObject obj, String key, double fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            double val = obj.get(key).getAsDouble();
            return Double.isFinite(val) ? val : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long readLong(JsonObject obj, String key, long fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsLong();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void loadMarketState() {
        if (!Files.exists(MARKET_STATE_FILE)) {
            saveMarketState();
            return;
        }

        try (BufferedReader reader = Files.newBufferedReader(MARKET_STATE_FILE, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (parsed == null || !parsed.isJsonObject()) {
                KyoEconomy.LOGGER.error("[KyoEconomy] market_state.json không phải JSON object hợp lệ, bỏ qua khôi phục trạng thái.");
                return;
            }
            JsonObject root = parsed.getAsJsonObject();

            if (root.has("last_daily_roll_date") && !root.get("last_daily_roll_date").isJsonNull() && root.get("last_daily_roll_date").isJsonPrimitive()) {
                try {
                    lastDailyRollDate = LocalDate.parse(root.get("last_daily_roll_date").getAsString());
                } catch (Exception ignored) {
                }
            }

            if (root.has("items") && root.get("items").isJsonObject()) {
                JsonObject itemsObj = root.getAsJsonObject("items");
                for (ShopItem shopItem : SHOP_ITEMS) {
                    if (!shopItem.isDynamic() || !itemsObj.has(shopItem.id) || !itemsObj.get(shopItem.id).isJsonObject()) {
                        continue;
                    }

                    JsonObject stateObj = itemsObj.getAsJsonObject(shopItem.id);
                    double demand = readFiniteDouble(stateObj, "demand_score", 0.0);
                    double wave = readFiniteDouble(stateObj, "market_wave", 0.0);
                    long locked = Math.max(0L, readLong(stateObj, "locked_price", 0L));
                    long savedMin = readLong(stateObj, "min_price", shopItem.minPrice);
                    long savedMax = readLong(stateObj, "max_price", shopItem.maxPrice);

                    boolean boundsUnchanged = (savedMin == shopItem.minPrice && savedMax == shopItem.maxPrice);
                    shopItem.restoreMarketState(demand, wave, locked, boundsUnchanged);
                }
            }
            marketStateDirty = false;
        } catch (Exception e) {
            KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi đọc file market_state.json!", e);
        }
    }

    public static void saveMarketState() {
        synchronized (IO_LOCK) {
            try {
                JsonObject root = new JsonObject();
                LocalDate rollDateSnapshot = lastDailyRollDate;
                if (rollDateSnapshot != null) {
                    root.addProperty("last_daily_roll_date", rollDateSnapshot.toString());
                }

                JsonObject itemsObj = new JsonObject();
                for (ShopItem shopItem : SHOP_ITEMS) {
                    if (!shopItem.isDynamic()) continue;
                    double safeDemand = Double.isFinite(shopItem.getDemandScore()) ? shopItem.getDemandScore() : 0.0;
                    double safeWave = Double.isFinite(shopItem.getMarketWave()) ? shopItem.getMarketWave() : 0.0;
                    JsonObject stateObj = new JsonObject();
                    stateObj.addProperty("demand_score", Math.round(safeDemand * 100000.0) / 100000.0);
                    stateObj.addProperty("market_wave", Math.round(safeWave * 100000.0) / 100000.0);
                    stateObj.addProperty("locked_price", shopItem.getCurrentPrice());
                    stateObj.addProperty("min_price", shopItem.minPrice);
                    stateObj.addProperty("max_price", shopItem.maxPrice);
                    itemsObj.add(shopItem.id, stateObj);
                }
                root.add("items", itemsObj);

                writeJsonAtomically(MARKET_STATE_FILE, root);
                marketStateDirty = false;
            } catch (Exception e) {
                KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi lưu file market_state.json!", e);
            }
        }
    }

    public static ShopItem getShopItemById(String itemId) {
        for (ShopItem shopItem : SHOP_ITEMS) {
            if (shopItem.id.equals(itemId)) return shopItem;
        }
        return null;
    }

    public static boolean upsertShopItem(Item item, String name, long fixedPriceHao, long minPriceHao, long maxPriceHao, String category) {
        synchronized (IO_LOCK) {
            try {
                Files.createDirectories(CONFIG_DIR);
                JsonObject rootObject = readOrCreateRoot();
                JsonArray itemsArray = rootObject.getAsJsonArray("items");
                String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
                String safeCategory = normalizeCategory(category);

                List<JsonObject> objList = new ArrayList<>();
                JsonObject targetObj = null;
                String oldCategory = null;

                for (int i = 0; i < itemsArray.size(); i++) {
                    JsonElement el = itemsArray.get(i);
                    if (el == null || !el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("item_id") && itemId.equals(obj.get("item_id").getAsString())) {
                        targetObj = obj;
                        oldCategory = obj.has("category") ? normalizeCategory(obj.get("category").getAsString()) : "special";
                    } else {
                        objList.add(obj);
                    }
                }

                boolean isNewItem = (targetObj == null);
                boolean categoryChanged = (!isNewItem && !safeCategory.equals(oldCategory));

                if (targetObj == null) {
                    targetObj = new JsonObject();
                    targetObj.addProperty("item_id", itemId);
                    targetObj.addProperty("name", name);
                } else if (!targetObj.has("name")) {
                    targetObj.addProperty("name", name);
                }

                targetObj.addProperty("category", safeCategory);
                targetObj.remove("price");
                targetObj.remove("min_price");
                targetObj.remove("max_price");

                if (fixedPriceHao > 0L) {
                    targetObj.addProperty("price", fixedPriceHao / 1000.0);
                } else {
                    targetObj.addProperty("min_price", minPriceHao / 1000.0);
                    targetObj.addProperty("max_price", maxPriceHao / 1000.0);
                }

                if (isNewItem || categoryChanged) {
                    ShopItem candidate = parseShopItemFromJson(targetObj, 0);
                    int insertIndex = findSmartInsertIndex(objList, candidate);
                    objList.add(insertIndex, targetObj);
                } else {
                    int originalIndex = findOriginalIndex(itemsArray, itemId);
                    int safeIdx = Math.max(0, Math.min(objList.size(), originalIndex));
                    objList.add(safeIdx, targetObj);
                }

                JsonArray updatedArray = new JsonArray();
                for (JsonObject obj : objList) {
                    updatedArray.add(obj);
                }
                rootObject.add("items", updatedArray);

                // Xả điểm cung-cầu đang nằm trong RAM trước khi loadShop() nạp lại
                flushMarketStateIfDirty();
                writeRoot(rootObject);
                loadShop();
                saveMarketState();

                KyoEconomyAuditLog.logMarket(
                        isNewItem ? "SHOP_ADD" : "SHOP_UPDATE",
                        "item=" + itemId + " category=" + safeCategory
                                + " fixedHao=" + fixedPriceHao
                                + " minHao=" + minPriceHao
                                + " maxHao=" + maxPriceHao
                );
                return true;
            } catch (IOException e) {
                KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi cập nhật vật phẩm trong shop.json!", e);
                return false;
            }
        }
    }

    /**
     * Sắp xếp lại toàn bộ shop.json theo Danh mục -> Phân nhóm vật liệu -> Bộ chất liệu -> Giá tăng dần.
     */
    public static boolean sortShopSmartly() {
        synchronized (IO_LOCK) {
            try {
                if (!Files.exists(SHOP_FILE)) return false;
                JsonObject rootObject = readOrCreateRoot();
                JsonArray itemsArray = rootObject.getAsJsonArray("items");

                record SortEntry(JsonObject json, ShopItem item) {}
                List<SortEntry> entries = new ArrayList<>();
                for (int i = 0; i < itemsArray.size(); i++) {
                    JsonElement el = itemsArray.get(i);
                    if (el == null || !el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    ShopItem parsed = parseShopItemFromJson(obj, i);
                    if (parsed != null) {
                        entries.add(new SortEntry(obj, parsed));
                    }
                }

                List<ShopItem> allParsed = entries.stream().map(SortEntry::item).toList();
                Map<String, Long> setBasePrices = buildSetRepresentativePrices(allParsed);

                entries.sort((a, b) -> compareShopItems(a.item(), b.item(), setBasePrices));

                JsonArray sortedArray = new JsonArray();
                for (SortEntry entry : entries) {
                    sortedArray.add(entry.json());
                }
                rootObject.add("items", sortedArray);

                flushMarketStateIfDirty();
                writeRoot(rootObject);
                loadShop();
                saveMarketState();

                KyoEconomyAuditLog.logMarket("SHOP_SORT", "items=" + entries.size());
                return true;
            } catch (IOException e) {
                KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi sắp xếp lại shop.json!", e);
                return false;
            }
        }
    }

    private static int findOriginalIndex(JsonArray array, String itemId) {
        for (int i = 0; i < array.size(); i++) {
            JsonElement el = array.get(i);
            if (el == null || !el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("item_id") && itemId.equals(obj.get("item_id").getAsString())) {
                return i;
            }
        }
        return array.size();
    }

    private static int findSmartInsertIndex(List<JsonObject> existingObjs, ShopItem newItem) {
        if (newItem == null || existingObjs.isEmpty()) return existingObjs.size();

        List<ShopItem> parsedList = new ArrayList<>();
        for (int i = 0; i < existingObjs.size(); i++) {
            ShopItem parsed = parseShopItemFromJson(existingObjs.get(i), i);
            parsedList.add(parsed);
        }

        List<ShopItem> combined = new ArrayList<>();
        for (ShopItem s : parsedList) {
            if (s != null) combined.add(s);
        }
        combined.add(newItem);
        Map<String, Long> setBasePrices = buildSetRepresentativePrices(combined);

        int lastSameCategoryIdx = -1;
        for (int i = 0; i < parsedList.size(); i++) {
            ShopItem other = parsedList.get(i);
            if (other == null) continue;

            if (other.category.equalsIgnoreCase(newItem.category)) {
                lastSameCategoryIdx = i;
                if (compareShopItems(newItem, other, setBasePrices) < 0) {
                    return i;
                }
            } else if (lastSameCategoryIdx >= 0) {
                return lastSameCategoryIdx + 1;
            }
        }

        return lastSameCategoryIdx >= 0 ? lastSameCategoryIdx + 1 : existingObjs.size();
    }

    // =========================================================================
    // BỘ SO SÁNH PHÂN NHÓM VẬT LIỆU, BỘ CHẤT LIỆU & BẬC GIÁ
    // =========================================================================
    private static Map<String, Long> buildSetRepresentativePrices(List<ShopItem> items) {
        Map<String, Long> setPrices = new HashMap<>();
        for (ShopItem item : items) {
            String path = Identifier.parse(item.id).getPath().toLowerCase(Locale.ROOT);
            int subGroup = getSubGroupRank(item.category, path);
            String setKey = item.category + ":" + subGroup + ":" + extractSetKey(path);
            long refPrice = getReferencePriceHao(item);

            if (!setPrices.containsKey(setKey) || isPrimarySetPiece(path)) {
                setPrices.put(setKey, refPrice);
            }
        }
        return setPrices;
    }

    private static int compareShopItems(ShopItem a, ShopItem b, Map<String, Long> setBasePrices) {
        int catA = CATEGORY_ORDER.indexOf(a.category);
        int catB = CATEGORY_ORDER.indexOf(b.category);
        if (catA < 0) catA = 99;
        if (catB < 0) catB = 99;
        if (catA != catB) return Integer.compare(catA, catB);

        String pathA = Identifier.parse(a.id).getPath().toLowerCase(Locale.ROOT);
        String pathB = Identifier.parse(b.id).getPath().toLowerCase(Locale.ROOT);

        int subA = getSubGroupRank(a.category, pathA);
        int subB = getSubGroupRank(b.category, pathB);
        if (subA != subB) return Integer.compare(subA, subB);

        String setKeyA = a.category + ":" + subA + ":" + extractSetKey(pathA);
        String setKeyB = b.category + ":" + subB + ":" + extractSetKey(pathB);

        long repPriceA = setBasePrices.getOrDefault(setKeyA, getReferencePriceHao(a));
        long repPriceB = setBasePrices.getOrDefault(setKeyB, getReferencePriceHao(b));
        if (repPriceA != repPriceB) return Long.compare(repPriceA, repPriceB);

        if (!setKeyA.equals(setKeyB)) {
            return setKeyA.compareTo(setKeyB);
        }

        int partA = getSetPartOrder(pathA);
        int partB = getSetPartOrder(pathB);
        if (partA != partB) return Integer.compare(partA, partB);

        long refA = getReferencePriceHao(a);
        long refB = getReferencePriceHao(b);
        if (refA != refB) return Long.compare(refA, refB);

        return a.id.compareTo(b.id);
    }

    private static long getReferencePriceHao(ShopItem item) {
        return item.minPrice > 0L ? item.minPrice : Math.max(1L, item.price);
    }

    private static int getSubGroupRank(String category, String path) {
        return switch (category) {
            case "blocks" -> {
                if (isNaturalEarthOrStone(path)) yield 10;
                if (isWoodFamilyBlock(path)) yield 20;
                if (path.endsWith("_banner") || path.equals("obsidian") || path.equals("crying_obsidian")
                        || path.equals("beacon") || path.equals("conduit") || path.equals("dragon_egg")) {
                    yield 40;
                }
                yield 30;
            }
            case "food" -> {
                if (path.equals("kelp") || path.equals("lily_pad") || path.equals("egg")
                        || path.equals("sugar_cane") || path.equals("cocoa_beans") || path.equals("nether_wart")) {
                    yield 10;
                }
                if (path.contains("wheat") || path.contains("carrot") || path.contains("potato")
                        || path.contains("beetroot") || path.contains("melon") || path.contains("pumpkin")) {
                    yield 20;
                }
                if (path.contains("cod") || path.contains("salmon") || path.contains("pufferfish")
                        || path.contains("tropical_fish") || path.contains("chicken") || path.contains("beef")
                        || path.contains("porkchop") || path.contains("mutton") || path.contains("rabbit")) {
                    yield 30;
                }
                yield 40;
            }
            case "materials" -> {
                if (path.equals("bone_meal") || path.equals("stick") || path.equals("bowl")
                        || path.equals("glass_bottle") || path.equals("flint") || path.equals("paper")
                        || path.equals("book") || path.equals("clay_ball")) {
                    yield 10;
                }
                if (path.equals("coal") || path.equals("charcoal") || path.equals("quartz")
                        || path.equals("redstone") || path.equals("lapis_lazuli")) {
                    yield 20;
                }
                yield 30;
            }
            case "equipment" -> {
                if (path.endsWith("_helmet") || path.endsWith("_chestplate") || path.endsWith("_leggings")
                        || path.endsWith("_boots") || path.endsWith("_cap") || path.endsWith("_tunic")
                        || path.endsWith("_pants")) {
                    yield 40;
                }
                if (path.endsWith("_sword") || path.endsWith("_pickaxe") || path.endsWith("_axe")
                        || path.endsWith("_shovel") || path.endsWith("_hoe")) {
                    yield 30;
                }
                if (path.contains("bow") || path.contains("arrow")) {
                    yield 20;
                }
                yield 10;
            }
            default -> 10;
        };
    }

    private static boolean isNaturalEarthOrStone(String path) {
        return path.equals("dirt") || path.equals("grass_block") || path.equals("podzol")
                || path.equals("mycelium") || path.equals("mud") || path.equals("clay")
                || path.equals("sand") || path.equals("red_sand") || path.equals("gravel")
                || path.equals("cobblestone") || path.equals("cobbled_deepslate") || path.equals("stone")
                || path.equals("granite") || path.equals("andesite") || path.equals("diorite")
                || path.equals("deepslate") || path.equals("tuff") || path.equals("calcite")
                || path.equals("netherrack") || path.equals("end_stone") || path.equals("basalt") || path.equals("blackstone");
    }

    private static boolean isWoodFamilyBlock(String path) {
        return path.startsWith("oak_") || path.startsWith("spruce_") || path.startsWith("birch_")
                || path.startsWith("jungle_") || path.startsWith("acacia_") || path.startsWith("dark_oak_")
                || path.startsWith("mangrove_") || path.startsWith("cherry_") || path.startsWith("pale_oak_")
                || path.startsWith("bamboo_") || path.startsWith("crimson_") || path.startsWith("warped_")
                || path.startsWith("stripped_") || path.endsWith("_log") || path.endsWith("_wood")
                || path.endsWith("_stem") || path.endsWith("_hyphae") || path.endsWith("_planks");
    }

    private static String extractSetKey(String path) {
        String normalized = path;
        String[] modifiers = {"stripped_", "waxed_"};
        for (String mod : modifiers) {
            if (normalized.startsWith(mod)) {
                normalized = normalized.substring(mod.length());
            }
        }

        if (normalized.endsWith("_seeds")) {
            return normalized.substring(0, normalized.length() - "_seeds".length());
        }

        int firstUnderscore = normalized.indexOf('_');
        if (firstUnderscore > 0) {
            String prefix = normalized.substring(0, firstUnderscore);
            if (normalized.startsWith("dark_oak_")) return "dark_oak";
            if (normalized.startsWith("pale_oak_")) return "pale_oak";
            return switch (prefix) {
                case "oak", "spruce", "birch", "jungle", "acacia", "mangrove", "cherry", "bamboo", "crimson", "warped",
                     "wooden", "stone", "copper", "iron", "golden", "diamond", "netherite", "leather", "chainmail" -> prefix;
                default -> normalized;
            };
        }

        return normalized;
    }

    private static boolean isPrimarySetPiece(String path) {
        return path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_chestplate")
                || path.endsWith("_sword") || path.equals("wheat") || path.equals("beetroot");
    }

    private static int getSetPartOrder(String path) {
        if (path.endsWith("_log") || path.endsWith("_stem")) return 1;
        if (path.endsWith("_wood") || path.endsWith("_hyphae")) return 2;
        if (path.startsWith("stripped_")) return 3;
        if (path.endsWith("_planks")) return 4;
        if (path.endsWith("_stairs")) return 5;
        if (path.endsWith("_slab")) return 6;
        if (path.endsWith("_fence")) return 7;
        if (path.endsWith("_fence_gate")) return 8;
        if (path.endsWith("_door")) return 9;
        if (path.endsWith("_trapdoor")) return 10;
        if (path.endsWith("_leaves")) return 11;
        if (path.endsWith("_sapling")) return 12;

        if (path.endsWith("_helmet") || path.endsWith("_cap")) return 1;
        if (path.endsWith("_chestplate") || path.endsWith("_tunic")) return 2;
        if (path.endsWith("_leggings") || path.endsWith("_pants")) return 3;
        if (path.endsWith("_boots")) return 4;

        if (path.endsWith("_sword")) return 1;
        if (path.endsWith("_pickaxe")) return 2;
        if (path.endsWith("_axe")) return 3;
        if (path.endsWith("_shovel")) return 4;
        if (path.endsWith("_hoe")) return 5;

        if (path.endsWith("_seeds")) return 1;
        return 2;
    }

    public static boolean removeShopItem(String itemId) {
        synchronized (IO_LOCK) {
            try {
                if (!Files.exists(SHOP_FILE)) return false;
                JsonObject rootObject = readOrCreateRoot();
                JsonArray itemsArray = rootObject.getAsJsonArray("items");
                boolean removed = false;

                for (int i = itemsArray.size() - 1; i >= 0; i--) {
                    JsonElement el = itemsArray.get(i);
                    if (el == null || !el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("item_id") && itemId.equals(obj.get("item_id").getAsString())) {
                        itemsArray.remove(i);
                        removed = true;
                    }
                }

                if (removed) {
                    flushMarketStateIfDirty();
                    writeRoot(rootObject);
                    loadShop();
                    saveMarketState();
                    KyoEconomyAuditLog.logMarket("SHOP_REMOVE", "item=" + itemId);
                }
                return removed;
            } catch (IOException e) {
                KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi xóa vật phẩm khỏi shop.json!", e);
                return false;
            }
        }
    }

    private static JsonObject readOrCreateRoot() throws IOException {
        JsonObject rootObject;
        if (Files.exists(SHOP_FILE)) {
            try (BufferedReader reader = Files.newBufferedReader(SHOP_FILE, StandardCharsets.UTF_8)) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (parsed == null || !parsed.isJsonObject()) {
                    throw new IOException("shop.json hiện tại bị lỗi cấu trúc, hủy ghi đè để tránh mất dữ liệu!");
                }
                rootObject = parsed.getAsJsonObject();
            } catch (RuntimeException e) {
                throw new IOException("shop.json lỗi cú pháp JSON: " + e.getMessage(), e);
            }
        } else {
            rootObject = new JsonObject();
        }
        if (!rootObject.has("items") || !rootObject.get("items").isJsonArray()) {
            rootObject.add("items", new JsonArray());
        }
        return rootObject;
    }

    private static void writeRoot(JsonObject rootObject) throws IOException {
        writeJsonAtomically(SHOP_FILE, rootObject);
    }

    private static void writeJsonAtomically(Path target, JsonObject data) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tempFile = target.resolveSibling(target.getFileName().toString() + ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
                writer.flush();
            }
            try {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private static void createDefaultConfig() {
        try {
            Files.createDirectories(CONFIG_DIR);
            JsonObject rootObject = new JsonObject();
            rootObject.add("items", new JsonArray());
            writeRoot(rootObject);
        } catch (IOException e) {
            KyoEconomy.LOGGER.error("[KyoEconomy] Không thể tạo file shop.json mặc định!", e);
        }
    }
}