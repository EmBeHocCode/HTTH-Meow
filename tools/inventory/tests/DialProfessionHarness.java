package client;

import activities.Learn_Skill;
import core.Manager;
import core.MenuController;
import database.SQL;
import io.Message;
import io.Session;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import org.json.simple.JSONArray;
import org.json.simple.JSONValue;
import template.*;

/** Real menu, confirmation, persistence and skill packets; JDBC/transport stay isolated. */
public class DialProfessionHarness {
    private static int checks, writes;
    private static boolean failSave, missingRow;
    private static String[] saved;

    private static class TestPlayer extends Player {
        TestPlayer() { super(new Session(), "dial-test"); }
        @Override public void update_info_to_all() { } // No world/battle state in this isolated fixture.
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static Skill_Template template(int index, int id, int type, int level, String name) {
        Skill_Template result = new Skill_Template(index, id, (short) 92, (byte) type, (byte) 0, name, (short) 0, (short) 120);
        result.getData((byte) 1, (short) 120, 25, (short) 0, 0, (byte) 1, "Fixture", (byte) level, (byte) 0);
        result.op = new ArrayList<>();
        return result;
    }

    private static Player player() {
        Player p = new TestPlayer(); p.id = 42; p.level = 100; p.clazz = 1;
        p.item = new Item(p);
        p.item.bag3 = new Item_wear[Item.BAG_LIMIT]; p.item.box3 = new Item_wear[Item.BOX_LIMIT];
        p.item.bag47 = new ArrayList<>(); p.item.box47 = new ArrayList<>();
        p.skill_point = new ArrayList<>(); p.list_can_combo = new ArrayList<>();
        Skill_info base = new Skill_info(); base.temp = template(0, 0, 1, 1, "Attack");
        p.skill_point.add(base);
        p.map = new map.Map(); p.map.template = new map.MapTemplate();
        p.map.template.id = 189; p.map.template.npcs = new ArrayList<>();
        map.Npc wipper = new map.Npc(); wipper.iditem = -140;
        p.map.template.npcs.add(wipper);
        p.update_ngoc(500);
        return p;
    }

    private static void request(Player p) throws Exception {
        Message data = new Message(0);
        data.writer().writeShort(980); data.writer().writeByte(0); data.writer().writeByte(5);
        MenuController.process_menu(p, new Message((byte) 0, data.getData()));
    }

    private static void confirm(Player p, boolean yes) throws Exception {
        Message data = new Message(-11);
        data.writer().writeShort(55); data.writer().writeByte(yes ? 0 : 1);
        ClientYesNo.process(p, new Message((byte) -11, data.getData()));
    }

    private static Skill_info profession(Player p) {
        return p.skill_point.stream().filter(s -> s.temp.ID == 5000).findFirst().orElse(null);
    }

    private static Connection database() {
        return (Connection) Proxy.newProxyInstance(DialProfessionHarness.class.getClassLoader(), new Class<?>[]{Connection.class},
            (connection, method, args) -> {
                if (!method.getName().equals("prepareStatement")) return null;
                check(args[0].equals("UPDATE `players` SET `point_inven` = ?, `skill` = ? WHERE `id` = ?"),
                        "Ruby and skill must persist in one UPDATE");
                java.util.Map<Integer, Object> values = new HashMap<>();
                return Proxy.newProxyInstance(DialProfessionHarness.class.getClassLoader(), new Class<?>[]{PreparedStatement.class},
                    (statement, operation, params) -> {
                        if (operation.getName().equals("setString") || operation.getName().equals("setInt")) values.put((Integer) params[0], params[1]);
                        if (operation.getName().equals("executeUpdate")) {
                            if (failSave) throw new SQLException("Fixture save failure", "TEST");
                            if (missingRow) return 0;
                            saved = new String[]{(String) values.get(1), (String) values.get(2)};
                            writes++; return 1;
                        }
                        return null;
                    });
            });
    }

    public static void main(String[] args) throws Exception {
        SQL.connection = database();
        Manager.gI().exp = 1;
        Skill_Template.ENTRYS = new ArrayList<>();
        for (int level = 1; level <= 6; level++) Skill_Template.ENTRYS.add(template(660 + level, 5000, 6, level, "Chế tạo DIAL"));
        Player p = player();
        Message menu = new Message(0); menu.writer().writeShort(-140); menu.writer().writeByte(0); menu.writer().writeByte(0);
        MenuController.process_menu(p, new Message((byte) 0, menu.getData()));
        Message menuResponse = p.conn.messages.get(p.conn.messages.size() - 1);
        DataInputStream menuData = new DataInputStream(new ByteArrayInputStream(menuResponse.getData()));
        check(menuData.readByte() == 0, "Menu uses existing text menu format");
        check(menuData.readShort() == 980, "Wipper crafting submenu retained");
        menuData.readByte();
        menuData.readUTF();
        check(menuData.readByte() == 6, "Learning is appended as sixth menu item without moving old actions");
        request(p);
        check(p.pendingDialLearningFee == 500 && p.get_ngoc() == 500 && profession(p) == null, "Prompt quotes 500 Ruby without charge");
        confirm(p, false);
        check(p.pendingDialLearningFee == -1 && p.get_ngoc() == 500 && profession(p) == null, "Cancel is free");
        confirm(p, true);
        check(writes == 0 && profession(p) == null, "Unsolicited confirmation ignored");
        request(p); confirm(p, true);
        check(p.get_ngoc() == 0 && profession(p).temp.indexSkillInServer == 661, "Paid learning grants level 1 at correct index");
        JSONArray points = (JSONArray) JSONValue.parse(saved[0]);
        JSONArray skills = (JSONArray) JSONValue.parse(saved[1]);
        check(((Number) points.get(1)).intValue() == 0 && skills.size() == 2, "Cost and complete existing skill list are saved atomically");
        JSONArray learnedData = (JSONArray) skills.get(1);
        check(Skill_Template.get_temp(((Number) learnedData.get(0)).intValue(), ((Number) learnedData.get(1)).longValue()).typeSkill == 6,
                "Saved skill reloads as a profession");
        check(((Number) points.get(12)).intValue() == 60 && ((Number) points.get(13)).intValue() == 60, "Learning preserves bag/chest metadata");
        Message skillPacket = new Message(-7); p.write_data_skill(skillPacket.writer(), profession(p));
        DataInputStream wire = new DataInputStream(new ByteArrayInputStream(skillPacket.getData()));
        check(wire.readShort() == 661 && wire.readShort() == 5000 && wire.readShort() == 92 && wire.readByte() == 6,
                "Existing client receives correct profession group and icon");
        int before = writes;
        confirm(p, true); request(p); confirm(p, true);
        check(writes == before && p.get_ngoc() == 0 && p.skill_point.size() == 2, "Replayed/repeated learning cannot duplicate or charge");
        for (int level = 1; level < 6; level++) {
            p.update_skill_exp(5000, Skill_info.EXP[level - 1] - profession(p).exp);
            check(profession(p).temp.Lv_RQ == level + 1, "Existing profession XP reaches level " + (level + 1));
        }
        check(!Skill_Template.upgrade_skill(profession(p), p.clazz), "No profession level above 6");
        p = player(); p.update_ngoc(-1); request(p); confirm(p, true);
        check(profession(p) == null && p.get_ngoc() == 499, "Insufficient funds do not learn or charge");
        p = player(); request(p); p.update_ngoc(-1); confirm(p, true);
        check(profession(p) == null && p.get_ngoc() == 499, "Funds rechecked after prompt");
        p = player(); p.time_ttvt = 49; request(p);
        check(p.pendingDialLearningFee == 500, "49 trials still require payment");
        p = player(); p.time_ttvt = 50; p.update_ngoc(-500); request(p); confirm(p, true);
        check(profession(p) != null && p.get_ngoc() == 0, "50 trials unlock free learning with zero Ruby");
        p = player(); request(p); p.pendingDialLearningUntil = 0; confirm(p, true);
        check(profession(p) == null && p.get_ngoc() == 500, "Expired quote is ignored");
        p = player(); request(p); p.map.template.npcs.clear(); confirm(p, true);
        check(profession(p) == null && p.get_ngoc() == 500, "Leaving Wipper's map invalidates learning");
        p = player(); p.map.template.npcs.clear(); request(p); confirm(p, true);
        check(profession(p) == null && p.pendingDialLearningFee == -1, "Spoofed menu cannot learn remotely");
        p = player(); request(p); failSave = true; confirm(p, true); failSave = false;
        check(profession(p) == null && p.get_ngoc() == 500 && p.skill_point.size() == 1, "Database exception restores Ruby and old skills");
        p = player(); request(p); missingRow = true; confirm(p, true); missingRow = false;
        check(profession(p) == null && p.get_ngoc() == 500, "Zero-row save also restores Ruby and skill");
        p = player(); Skill_Template.ENTRYS.clear(); request(p); confirm(p, true);
        check(profession(p) == null && p.get_ngoc() == 500, "Missing catalog does not charge or crash");
        System.out.println("DIAL profession checks passed: " + checks + "; atomic learning saves: " + writes);
    }
}
