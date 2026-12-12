package client;

import core.Service;
import database.SQL;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.json.simple.JSONArray;
import template.ItemBag47;

/** Paid expansions are persisted with their cost before the client sees success. */
public final class InventoryExpansion {
    public static final int CHEST_RUBY_PRICE = 50;
    public static final int CHEST_CONFIRM_ID = 7001;

    enum Result { SUCCESS, LIMIT, NO_HAMMER, NO_RUBY, CANCELLED, STALE, SAVE_FAILED }

    private InventoryExpansion() { }

    public static void useBagHammer(Player p) throws IOException {
        Result result = expandBag(p);
        if (result == Result.SUCCESS) {
            p.item.send_maxbag_Inventory();
            p.item.update_Inventory(-1, false);
            Service.send_box_ThongBao_OK(p, "Đã mở thêm 1 ô hành trang: "
                    + p.item.max_bag + "/" + Item.BAG_LIMIT + " ô.");
        } else {
            Service.send_box_ThongBao_OK(p, message(result));
        }
    }

    static Result expandBag(Player p) {
        synchronized (p) {
            if (p.item.max_bag >= Item.BAG_LIMIT) return Result.LIMIT;
            for (int i = 0; i < p.item.bag47.size(); i++) {
                ItemBag47 hammer = p.item.bag47.get(i);
                if (hammer.category != 4 || hammer.id != Item.BAG_HAMMER_ID || hammer.quant < 1) continue;
                short oldQuantity = hammer.quant;
                int oldCapacity = p.item.max_bag;
                p.item.remove_item47(4, Item.BAG_HAMMER_ID, 1);
                p.item.max_bag++;
                if (save(p)) return Result.SUCCESS;
                p.item.max_bag = oldCapacity;
                hammer.quant = oldQuantity;
                if (!p.item.bag47.contains(hammer)) p.item.bag47.add(i, hammer);
                return Result.SAVE_FAILED;
            }
            return Result.NO_HAMMER;
        }
    }

    public static void requestChest(Player p) throws IOException {
        synchronized (p) {
            p.pendingChestCapacity = -1;
            if (p.item.max_box >= Item.BOX_LIMIT) {
                Service.send_box_ThongBao_OK(p, "Rương đã đạt tối đa " + Item.BOX_LIMIT + " ô.");
            } else if (p.get_ngoc() < CHEST_RUBY_PRICE) {
                Service.send_box_ThongBao_OK(p, message(Result.NO_RUBY));
            } else {
                p.pendingChestCapacity = p.item.max_box;
                p.pendingChestExpansionUntil = System.currentTimeMillis() + 60_000L;
                Service.send_box_yesno(p, CHEST_CONFIRM_ID, "Mở rộng rương",
                        "Dùng " + CHEST_RUBY_PRICE + " Ruby mở thêm 1 ô rương?\n"
                        + p.item.max_box + " → " + (p.item.max_box + 1) + "/" + Item.BOX_LIMIT + " ô.",
                        new String[]{"Mở rộng", "Hủy"}, new byte[]{-1, -1});
            }
        }
    }

    public static void confirmChest(Player p, boolean accepted) throws IOException {
        Result result = expandChest(p, accepted);
        if (result == Result.SUCCESS) {
            p.item.send_maxbox_Inventory();
            p.item.update_assets_Inventory(false);
            p.item.update_assets_Box(false);
            // Recreate the existing chest tab so its scroll range follows the new size.
            Service.Send_UI_Shop(p, 99);
            Service.send_box_ThongBao_OK(p, "Đã mở thêm 1 ô rương: "
                    + p.item.max_box + "/" + Item.BOX_LIMIT + " ô.");
        } else if (result != Result.CANCELLED && result != Result.STALE) {
            Service.send_box_ThongBao_OK(p, result == Result.LIMIT
                    ? "Rương đã đạt tối đa " + Item.BOX_LIMIT + " ô." : message(result));
        }
    }

    static Result expandChest(Player p, boolean accepted) {
        synchronized (p) {
            int expected = p.pendingChestCapacity;
            p.pendingChestCapacity = -1; // Every confirmation can be consumed only once.
            if (!accepted) return Result.CANCELLED;
            if (expected < 0 || expected != p.item.max_box
                    || p.pendingChestExpansionUntil < System.currentTimeMillis()) return Result.STALE;
            if (p.item.max_box >= Item.BOX_LIMIT) return Result.LIMIT;
            if (p.get_ngoc() < CHEST_RUBY_PRICE) return Result.NO_RUBY;
            p.update_ngoc(-CHEST_RUBY_PRICE);
            p.item.max_box++;
            if (save(p)) return Result.SUCCESS;
            p.item.max_box--;
            p.update_ngoc(CHEST_RUBY_PRICE);
            return Result.SAVE_FAILED;
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean save(Player p) {
        // Same JSON layout as normal autosave; no SQL schema migration is needed.
        // Capacity + Ruby balance + remaining hammers commit in one atomic UPDATE.
        JSONArray stacks = new JSONArray();
        for (ItemBag47 item : p.item.bag47) {
            JSONArray entry = new JSONArray();
            entry.add(item.category);
            entry.add(item.id);
            entry.add(item.quant);
            stacks.add(entry);
        }
        try (Connection connection = SQL.gI().getCon()) {
            if (connection == null) return false;
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE `players` SET `point_inven` = ?, `bag47` = ? WHERE `id` = ?")) {
                statement.setQueryTimeout(10);
                statement.setString(1, p.inventory_point_data().toJSONString());
                statement.setString(2, stacks.toJSONString());
                statement.setInt(3, p.id);
                return statement.executeUpdate() == 1;
            }
        } catch (SQLException e) {
            System.err.println("Inventory expansion could not be saved for player id " + p.id
                    + " (SQL state " + e.getSQLState() + "). No expansion was applied.");
            return false;
        }
    }

    private static String message(Result result) {
        switch (result) {
            case LIMIT: return "Hành trang đã đạt tối đa " + Item.BAG_LIMIT + " ô.";
            case NO_HAMMER: return "Bạn không có Búa đục túi Cấp 1.";
            case NO_RUBY: return "Cần " + CHEST_RUBY_PRICE + " Ruby để mở thêm 1 ô rương.";
            default: return "Chưa lưu được dữ liệu. Ô chứa và vật phẩm/Ruby được giữ nguyên, vui lòng thử lại.";
        }
    }
}
