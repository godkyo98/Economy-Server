package kyoeconomy.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class KyoEconomyState extends SavedData {

    public final HashMap<UUID, Long> balances = new HashMap<>();

    // 1. Giữ nguyên định dạng UUID chuỗi để tương thích ngược với dữ liệu data.dat cũ
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.comapFlatMap(
            str -> {
                try {
                    return DataResult.success(UUID.fromString(str));
                } catch (IllegalArgumentException e) {
                    return DataResult.error(() -> "Invalid UUID string: " + str);
                }
            },
            UUID::toString
    );

    // 2. Codec cho KyoEconomyState (bỏ qua giá trị <= 0 khi nạp để file gọn và sạch số dư âm lỗi)
    public static final Codec<KyoEconomyState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(UUID_CODEC, Codec.LONG).optionalFieldOf("balances", Map.of()).forGetter(state -> state.balances)
    ).apply(instance, map -> {
        KyoEconomyState state = new KyoEconomyState();
        if (map != null) {
            map.forEach((uuid, bal) -> {
                if (uuid != null && bal != null && bal > 0L) {
                    state.balances.put(uuid, bal);
                }
            });
        }
        return state;
    }));

    // 3. Khai báo TYPE truyền CODEC vào tham số thứ 3
    private static final SavedDataType<KyoEconomyState> TYPE = new SavedDataType<>(
            Identifier.parse("kyoeconomy:data"),
            KyoEconomyState::new,
            CODEC,
            null
    );

    // 4. Hàm lấy dữ liệu từ Server
    public static KyoEconomyState getServerState(MinecraftServer server) {
        SavedDataStorage dataStorage = server.overworld().getDataStorage();
        return dataStorage.computeIfAbsent(TYPE);
    }

    // --- Các hàm tiện ích thao tác Tiền tệ (chặn số âm & tràn số long) ---

    public long getBalance(UUID uuid) {
        if (uuid == null) return 0L;
        Long val = balances.get(uuid);
        return (val != null && val > 0L) ? val : 0L;
    }

    public void addBalance(UUID uuid, long amount) {
        if (uuid == null || amount <= 0L) return;
        long current = getBalance(uuid);
        long next = (Long.MAX_VALUE - current < amount) ? Long.MAX_VALUE : (current + amount);
        Long prev = balances.put(uuid, next);
        if (!Long.valueOf(next).equals(prev)) {
            this.setDirty();
        }
    }

    public boolean removeBalance(UUID uuid, long amount) {
        if (uuid == null || amount <= 0L) return false;
        long current = getBalance(uuid);
        if (current < amount) {
            return false;
        }
        long next = current - amount;
        if (next == 0L) {
            balances.remove(uuid);
        } else {
            balances.put(uuid, next);
        }
        this.setDirty();
        return true;
    }

    public void setBalance(UUID uuid, long amount) {
        if (uuid == null) return;
        long safe = Math.max(0L, amount);
        if (safe == 0L) {
            if (balances.remove(uuid) != null) {
                this.setDirty();
            }
            return;
        }
        Long prev = balances.put(uuid, safe);
        if (!Long.valueOf(safe).equals(prev)) {
            this.setDirty();
        }
    }
}