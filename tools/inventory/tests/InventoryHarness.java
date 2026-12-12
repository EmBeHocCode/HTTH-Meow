package client;

import database.SQL;
import io.Message;
import io.Session;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import org.json.simple.JSONArray;
import org.json.simple.JSONValue;
import template.*;

/** Actual game classes + an in-memory JDBC/transport boundary; no server startup. */
public class InventoryHarness {
    private static int checks, writes;
    private static boolean failSave;
    private static final Map<Integer, String[]> saved = new HashMap<>();

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static Player player() {
        Player p = new Player(new Session(), "inventory-test");
        p.id = 42;
        p.item = new Item(p);
        p.item.bag3 = new Item_wear[Item.BAG_LIMIT];
        p.item.box3 = new Item_wear[Item.BOX_LIMIT];
        p.item.bag47 = new ArrayList<>();
        p.item.box47 = new ArrayList<>();
        p.item.save_item_wear = new ArrayList<>();
        p.item.save_item_47 = new ArrayList<>();
        p.list_msg_cache = new LinkedBlockingQueue<>();
        return p;
    }

    private static Item_wear equipment() {
        Item_wear item = new Item_wear();
        item.template = new ItemTemplate3();
        item.template.id = 1;
        item.template.name = "Equipment";
        item.option_item = new ArrayList<>();
        item.option_item_2 = new ArrayList<>();
        item.mdakham = new short[0];
        ItemTemplate3.ENTRYS.clear();
        ItemTemplate3.ENTRYS.add(item.template);
        return item;
    }

    private static Connection memoryDatabase() {
        return (Connection) Proxy.newProxyInstance(InventoryHarness.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (connection, method, args) -> {
                    if (method.getName().equals("prepareStatement")) {
                        String sql = (String) args[0];
                        check(sql.equals("UPDATE `players` SET `point_inven` = ?, `bag47` = ? WHERE `id` = ?"),
                                "One UPDATE must persist capacity and costs together");
                        Map<Integer, Object> parameters = new HashMap<>();
                        return Proxy.newProxyInstance(InventoryHarness.class.getClassLoader(),
                                new Class<?>[]{PreparedStatement.class}, (statement, operation, values) -> {
                                    String name = operation.getName();
                                    if (name.equals("setString") || name.equals("setInt")) {
                                        parameters.put((Integer) values[0], values[1]);
                                    } else if (name.equals("executeUpdate")) {
                                        if (failSave) throw new SQLException("Fixture failure", "TEST");
                                        saved.put((Integer) parameters.get(3), new String[]{
                                                (String) parameters.get(1), (String) parameters.get(2)});
                                        writes++;
                                        return 1;
                                    }
                                    return null;
                                });
                    }
                    return null;
                });
    }

    private static JSONArray points(Player p) { return (JSONArray) JSONValue.parse(saved.get(p.id)[0]); }
    private static JSONArray savedStacks(Player p) { return (JSONArray) JSONValue.parse(saved.get(p.id)[1]); }

    private static void capacityAndCosts() throws Exception {
        Player p = player();
        check(p.item.max_bag == 60 && p.item.max_box == 60, "New defaults are 60/60");
        JSONArray legacy = (JSONArray) JSONValue.parse("[1,2,3,4,5,6,7,8,9,10,11,12]");
        check(Item.savedCapacity(legacy, false) == 127 && Item.savedCapacity(legacy, true) == 100,
                "Legacy characters keep existing capacities");
        JSONArray fresh = (JSONArray) JSONValue.parse("[1,2,3,4,5,6,7,8,9,10,11,12,60,60]");
        check(Item.savedCapacity(fresh, false) == 60 && Item.savedCapacity(fresh, true) == 60,
                "New capacity metadata reloads");
        int before = writes;
        UseItem.use_item_potion(p, Item.BAG_HAMMER_ID);
        check(p.item.max_bag == 60 && writes == before, "No hammer cannot open or write");
        p.item.add_item_bag47(4, Item.BAG_HAMMER_ID, 175);
        for (int n = 0; n < 175; n++) UseItem.use_item_potion(p, Item.BAG_HAMMER_ID);
        check(p.item.max_bag == 235 && p.item.total_item_bag_by_id(4, 416) == 0,
                "175 hammers open exactly 175 slots");
        check(Item.savedCapacity(points(p), false) == 235 && savedStacks(p).isEmpty(),
                "Capacity and final hammer removal survive reload together");
        p.item.add_item_bag47(4, 416, 2);
        before = writes;
        UseItem.use_item_potion(p, 416);
        check(p.item.max_bag == 235 && p.item.total_item_bag_by_id(4, 416) == 2 && writes == before,
                "Bag cap never consumes a hammer");
        p.item.max_bag = 60;
        failSave = true;
        UseItem.use_item_potion(p, 416);
        check(p.item.max_bag == 60 && p.item.total_item_bag_by_id(4, 416) == 2,
                "Failed save restores a partially used hammer stack");
        p.item.remove_item47(4, 416, 1);
        UseItem.use_item_potion(p, 416);
        check(p.item.max_bag == 60 && p.item.total_item_bag_by_id(4, 416) == 1,
                "Failed save restores a fully removed hammer stack");
        failSave = false;
        p = player();
        InventoryExpansion.requestChest(p);
        check(p.pendingChestCapacity == -1, "Insufficient Ruby cannot create confirmation");
        p.update_ngoc(8500);
        InventoryExpansion.requestChest(p);
        check(p.get_ngoc() == 8500 && p.item.max_box == 60, "Prompt does not charge Ruby");
        InventoryExpansion.confirmChest(p, false);
        check(p.get_ngoc() == 8500 && p.item.max_box == 60, "Cancellation is free");
        InventoryExpansion.confirmChest(p, true);
        check(p.item.max_box == 60, "Unsolicited confirmation is ignored");
        for (int n = 0; n < 170; n++) {
            InventoryExpansion.requestChest(p);
            InventoryExpansion.confirmChest(p, true);
        }
        check(p.item.max_box == 230 && p.get_ngoc() == 0, "170 chest slots cost exactly 8500 Ruby");
        check(Item.savedCapacity(points(p), true) == 230 && ((Number) points(p).get(1)).intValue() == 0,
                "Chest size and Ruby balance survive reload together");
        p.update_ngoc(100);
        before = writes;
        InventoryExpansion.requestChest(p);
        InventoryExpansion.confirmChest(p, true);
        check(p.item.max_box == 230 && p.get_ngoc() == 100 && writes == before,
                "Chest cap never charges Ruby");
        p = player(); p.update_ngoc(50);
        InventoryExpansion.requestChest(p);
        failSave = true;
        InventoryExpansion.confirmChest(p, true);
        check(p.get_ngoc() == 50 && p.item.max_box == 60, "Failed save restores Ruby and chest size");
        failSave = false;
        InventoryExpansion.requestChest(p);
        p.update_ngoc(-1);
        InventoryExpansion.confirmChest(p, true);
        check(p.get_ngoc() == 49 && p.item.max_box == 60, "Rechecks funds at confirmation");
        p.update_ngoc(1);
        InventoryExpansion.requestChest(p);
        p.pendingChestExpansionUntil = 0;
        InventoryExpansion.confirmChest(p, true);
        check(p.get_ngoc() == 50 && p.item.max_box == 60, "Expired confirmation is free");
        InventoryExpansion.requestChest(p);
        InventoryExpansion.confirmChest(p, true);
        before = writes;
        InventoryExpansion.confirmChest(p, true);
        check(p.get_ngoc() == 0 && p.item.max_box == 61 && writes == before, "Replay cannot charge twice");
    }

    private static int readEquipment(DataInputStream in) throws Exception {
        int index = in.readShort(); in.readUTF();
        in.readByte(); in.readByte(); in.readShort(); in.readShort();
        for (int i = 0; i < 5; i++) in.readByte();
        in.readInt(); in.readShort(); in.readByte(); in.readByte();
        for (int list = 0; list < 2; list++) {
            int count = in.readByte();
            for (int i = 0; i < count; i++) { in.readByte(); in.readShort(); }
        }
        in.readByte(); int gems = in.readByte();
        for (int i = 0; i < gems; i++) in.readShort();
        return index;
    }

    private static Set<Integer> decode(List<Message> messages, int command, int type) throws Exception {
        Set<Integer> items = new HashSet<>();
        for (Message message : messages) {
            if (message.cmd != command) continue;
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(message.getData()));
            int action = in.readByte(), category = in.readByte();
            if (category != type) continue;
            if (action == 0) items.clear();
            int count = action == 0 ? in.readByte() : 1; // Same signed-byte bulk count as shipped Unity.
            check(count >= 0 && count <= 127, "Bulk counts fit the shipped client");
            for (int i = 0; i < count; i++) {
                if (type == 3) items.add(readEquipment(in));
                else { items.add((int) in.readShort()); in.readShort(); }
            }
            check(in.available() == 0, "Packet is fully consumed");
        }
        return items;
    }

    private static void storageAndWire() throws Exception {
        for (int count : new int[]{0, 60, 127, 128, 230, 235}) {
            Player p = player(); p.item.max_bag = 235; p.item.max_box = 230;
            for (int i = 0; i < count; i++) check(p.item.add_item_bag3(equipment()), "Equipment fits unlocked bag");
            p.item.update_Inventory(-1, false);
            check(decode(p.conn.messages, -12, 3).size() == count, "All equipment decodes at count " + count);
            if (count > 0) {
                Item_wear restored = new Item_wear();
                Item.readUpdateItem(Item.it_data_to_json(p.item.bag3[count - 1]).toJSONString(), restored);
                check(restored.index == count - 1, "Equipment index round-trips JSON above 127");
            }
            p.item.update_Inventory(-1, true);
            check(decode(new ArrayList<>(p.list_msg_cache), -12, 3).size() == count,
                    "Login cache retains every equipment packet");
            p = player(); p.item.max_bag = 235; p.item.max_box = 230;
            for (int i = 0; i < count; i++) check(p.item.add_item_bag47(4, 1000 + i, 1), "Stacks fit unlocked bag");
            p.item.update_Inventory(-1, false);
            check(decode(p.conn.messages, -12, 4).size() == count, "All stacks decode at count " + count);
            if (count <= 230) {
                p.item.box47 = new ArrayList<>(p.item.bag47);
                p.conn.messages.clear();
                p.item.update_Inventory_box(-1, false);
                check(decode(p.conn.messages, -32, 4).size() == count, "Chest stack packets decode at count " + count);
            }
        }
        Player p = player();
        for (int i = 0; i < 60; i++) p.item.add_item_bag47(4, 1000 + i, 1);
        check(!p.item.add_item_bag47(4, 2000, 1) && !p.item.add_item_bag3(equipment()), "Locked slots cannot be filled");
        check(p.item.add_item_bag47(4, 1000, 1), "Existing stacks still merge in a full bag");
        p = player(); p.item.max_bag = 235; p.item.max_box = 230;
        for (int i = 0; i < 235; i++) p.item.add_item_bag3(equipment());
        check(p.item.bag3[234].index == 234 && !p.item.add_item_bag3(equipment()), "Last bag slot is usable, 236th rejected");
        Message put = new Message(-32);
        put.writer().writeByte(1); put.writer().writeShort(234); put.writer().writeByte(3); put.writer().writeInt(1);
        PlayerChest.process(p, new Message((byte) -32, put.getData()));
        check(p.item.bag3[234] == null && p.item.box3[0] != null, "High-index equipment deposits intact");
        for (int i = 1; i < 230; i++) p.item.add_item_box3(equipment());
        check(p.item.box3[229].index == 229 && !p.item.add_item_box3(equipment()), "Last chest slot works, 231st rejected");
        Message get = new Message(-32);
        get.writer().writeByte(2); get.writer().writeShort(229); get.writer().writeByte(3); get.writer().writeInt(1);
        PlayerChest.process(p, new Message((byte) -32, get.getData()));
        check(p.item.box3[229] == null && p.item.bag3[234].index == 234, "High-index equipment withdraws intact");
        p.conn.messages.clear(); p.item.update_Inventory_box(-1, false);
        check(decode(p.conn.messages, -32, 3).size() == 229, "Large equipment chest decodes fully");
    }

    public static void main(String[] args) throws Exception {
        SQL.connection = memoryDatabase();
        capacityAndCosts();
        storageAndWire();
        System.out.println("Inventory expansion checks passed: " + checks + "; atomic saves: " + writes);
    }
}
