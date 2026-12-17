package kyoeconomy.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kyoeconomy.lang.KyoLang;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class KyoEconomyConfig {
    public static final Logger LOGGER = LoggerFactory.getLogger("kyoeconomy");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static List<String> CMD_BAL = new ArrayList<>(List.of("bal"));
    public static List<String> CMD_PAY = new ArrayList<>(List.of("pay"));
    public static List<String> CMD_ECO = new ArrayList<>(List.of("eco"));
    public static List<String> CMD_SHOP = new ArrayList<>(List.of("shop"));
    public static List<String> CMD_AH = new ArrayList<>(List.of("ah"));

    public static void loadConfig() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve("kyoeconomy");
        Path configFile = configDir.resolve("commands.json");

        try {
            Files.createDirectories(configDir);

            if (Files.exists(configFile)) {
                try (BufferedReader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    if (parsed == null || !parsed.isJsonObject()) {
                        LOGGER.error("[KyoEconomy] File commands.json không phải JSON object hợp lệ! Giữ nguyên cấu hình hiện tại.");
                    } else {
                        JsonObject jsonObject = parsed.getAsJsonObject();

                        boolean missingKey = !jsonObject.has("command_balance")
                                || !jsonObject.has("command_pay")
                                || !jsonObject.has("command_admin")
                                || !jsonObject.has("command_shop")
                                || !jsonObject.has("command_ah");

                        CMD_BAL = readAliases(jsonObject, "command_balance", List.of("bal"));
                        CMD_PAY = readAliases(jsonObject, "command_pay", List.of("pay"));
                        CMD_ECO = readAliases(jsonObject, "command_admin", List.of("eco"));
                        CMD_SHOP = readAliases(jsonObject, "command_shop", List.of("shop"));
                        CMD_AH = readAliases(jsonObject, "command_ah", List.of("ah"));

                        if (missingKey) {
                            saveConfig(configFile);
                        }
                    }
                }
            } else {
                saveConfig(configFile);
            }
        } catch (Exception e) {
            LOGGER.error("[KyoEconomy] Lỗi khi nạp file cấu hình commands.json!", e);
        }

        KyoLang.load();
    }

    private static List<String> readAliases(JsonObject jsonObject, String key, List<String> defaultValue) {
        if (!jsonObject.has(key)) return new ArrayList<>(defaultValue);

        JsonElement element = jsonObject.get(key);
        if (element == null || element.isJsonNull()) return new ArrayList<>(defaultValue);

        List<String> result = new ArrayList<>();
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String cleaned = sanitizeAlias(element.getAsString());
            if (!cleaned.isEmpty()) result.add(cleaned);
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                JsonElement item = array.get(i);
                if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    String cleaned = sanitizeAlias(item.getAsString());
                    if (!cleaned.isEmpty() && !result.contains(cleaned)) {
                        result.add(cleaned);
                    }
                }
            }
        }

        return result.isEmpty() ? new ArrayList<>(defaultValue) : result;
    }

    private static String sanitizeAlias(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isEmpty()) return "";
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.isWhitespace(c) || c == '/') {
                return "";
            }
        }
        return cleaned;
    }

    private static void saveConfig(Path configFile) {
        JsonObject rootObject = new JsonObject();
        writeAliasField(rootObject, "command_balance", CMD_BAL);
        writeAliasField(rootObject, "command_pay", CMD_PAY);
        writeAliasField(rootObject, "command_admin", CMD_ECO);
        writeAliasField(rootObject, "command_shop", CMD_SHOP);
        writeAliasField(rootObject, "command_ah", CMD_AH);

        Path tempFile = configFile.resolveSibling(configFile.getFileName().toString() + ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
                GSON.toJson(rootObject, writer);
                writer.flush();
            }
            try {
                Files.move(tempFile, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile, configFile, StandardCopyOption.REPLACE_EXISTING);
            }
            LOGGER.info("[KyoEconomy] Đã lưu file cấu hình lệnh (commands.json)!");
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            LOGGER.error("[KyoEconomy] Không thể lưu file commands.json!", e);
        }
    }

    private static void writeAliasField(JsonObject root, String key, List<String> aliases) {
        if (aliases == null || aliases.isEmpty()) return;
        if (aliases.size() == 1) {
            root.addProperty(key, aliases.getFirst());
        } else {
            JsonArray array = new JsonArray();
            for (String s : aliases) {
                array.add(s);
            }
            root.add(key, array);
        }
    }
}