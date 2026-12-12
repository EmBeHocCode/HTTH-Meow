package activities;

import java.io.IOException;
import client.Player;
import core.Service;
import database.SQL;
import io.Message;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import map.Npc;
import org.json.simple.JSONArray;
import template.Skill_Template;
import template.Skill_info;

public class Learn_Skill {
	public static final int DIAL_LEARN_CONFIRM_ID = 55;
	public static final int DIAL_LEARNING_FEE = 500;

	private static boolean at_wipper(Player p) {
		if (p.isdie || p.map == null || p.map.template == null || p.map.template.npcs == null) return false;
		for (Npc npc : p.map.template.npcs) if (npc.iditem == -140) return true;
		return false;
	}

	private static boolean knows_dial(Player p) {
		for (Skill_info skill : p.skill_point) {
			if (skill.temp != null && skill.temp.typeSkill == 6 && skill.temp.ID == 5000) return true;
		}
		return false;
	}

	private static Skill_Template dial_template() {
		Skill_Template skill = Skill_Template.get_temp(661, 0);
		return skill != null && skill.ID == 5000 && skill.typeSkill == 6 && skill.Lv_RQ == 1 ? skill : null;
	}

	public static void request_dial_learning(Player p) throws IOException {
		synchronized (p) {
			p.pendingDialLearningFee = -1;
			if (!at_wipper(p)) {
				Service.send_box_ThongBao_OK(p, "Hãy gặp Wipper để học nghề Chế tạo DIAL.");
				return;
			}
			if (knows_dial(p)) {
				Service.send_box_ThongBao_OK(p, "Bạn đã học nghề Chế tạo DIAL rồi.");
				return;
			}
			if (dial_template() == null) {
				Service.send_box_ThongBao_OK(p, "Chưa có dữ liệu nghề Chế tạo DIAL, hãy báo quản trị viên.");
				return;
			}
			int fee = p.time_ttvt >= 50 ? 0 : DIAL_LEARNING_FEE;
			if (p.get_ngoc() < fee) {
				Service.send_box_ThongBao_OK(p, "Cần 500 Ruby để học nghề. Hoàn thành 50 lượt Thử thách vệ thần để học miễn phí.");
				return;
			}
			p.pendingDialLearningFee = fee;
			p.pendingDialLearningUntil = System.currentTimeMillis() + 60_000L;
			Service.send_box_yesno(p, DIAL_LEARN_CONFIRM_ID, "Học nghề Chế tạo DIAL",
					fee == 0 ? "Bạn đã đủ 50 lượt Thử thách vệ thần. Học miễn phí nghề Chế tạo DIAL cấp 1?"
							: "Dùng 500 Ruby để học nghề Chế tạo DIAL cấp 1?",
					new String[]{"Học nghề", "Hủy"}, new byte[]{-1, -1});
		}
	}

	public static void confirm_dial_learning(Player p, boolean accepted) throws IOException {
		synchronized (p) {
			int quotedFee = p.pendingDialLearningFee;
			p.pendingDialLearningFee = -1;
			if (!accepted || quotedFee < 0 || p.pendingDialLearningUntil < System.currentTimeMillis()) return;
			if (!at_wipper(p)) {
				Service.send_box_ThongBao_OK(p, "Hãy quay lại gặp Wipper để học nghề.");
				return;
			}
			if (knows_dial(p)) {
				Service.send_box_ThongBao_OK(p, "Bạn đã học nghề Chế tạo DIAL rồi.");
				return;
			}
			int fee = p.time_ttvt >= 50 ? 0 : DIAL_LEARNING_FEE;
			if (fee > quotedFee || p.get_ngoc() < fee) {
				Service.send_box_ThongBao_OK(p, "Chưa đủ điều kiện học nghề, hãy chọn Học nghề tại Wipper để thử lại.");
				return;
			}
			Skill_Template template = dial_template();
			if (template == null) {
				Service.send_box_ThongBao_OK(p, "Chưa có dữ liệu nghề Chế tạo DIAL, hãy báo quản trị viên.");
				return;
			}
			Skill_info learned = new Skill_info();
			learned.temp = template;
			learned.exp = 0;
			p.skill_point.add(learned);
			p.update_ngoc(-fee);
			if (!save_dial_learning(p)) {
				p.skill_point.remove(learned);
				p.update_ngoc(fee);
				Service.send_box_ThongBao_OK(p, "Chưa lưu được nghề. Ruby được giữ nguyên, vui lòng thử lại.");
				return;
			}
			p.update_money();
			p.send_skill();
			p.update_info_to_all();
			Service.send_box_ThongBao_OK(p, "Học thành công Chế tạo DIAL cấp 1. Xem tại Chiêu nghề nghiệp.");
		}
	}

	@SuppressWarnings("unchecked")
	private static boolean save_dial_learning(Player p) {
		JSONArray skills = new JSONArray();
		for (Skill_info skill : p.skill_point) {
			JSONArray entry = new JSONArray();
			entry.add(skill.temp.indexSkillInServer);
			entry.add(skill.exp);
			entry.add(skill.lvdevil);
			entry.add(skill.devilpercent);
			skills.add(entry);
		}
		try (Connection connection = SQL.gI().getCon()) {
			if (connection == null) return false;
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE `players` SET `point_inven` = ?, `skill` = ? WHERE `id` = ?")) {
				statement.setQueryTimeout(10);
				statement.setString(1, p.inventory_point_data().toJSONString());
				statement.setString(2, skills.toJSONString());
				statement.setInt(3, p.id);
				return statement.executeUpdate() == 1;
			}
		} catch (SQLException e) {
			System.err.println("DIAL learning was not saved for player id " + p.id
					+ " (SQL state " + e.getSQLState() + "). Payment was not applied.");
			return false;
		}
	}

	public static void process(Player p, Message m2) throws IOException {
		byte act = m2.reader().readByte();
		short id = m2.reader().readShort();
		// System.out.println("act " + act);
		// System.out.println("id " + id);
		switch (act) {
			case 0: {
				Skill_info sk_temp = null;
				for (int i = 0; i < p.skill_point.size(); i++) {
					if (p.skill_point.get(i).temp.Lv_RQ == -1
							&& p.skill_point.get(i).temp.indexSkillInServer == id) {
						sk_temp = p.skill_point.get(i);
						break;
					}
				}
				if (sk_temp == null) {
					for (int i = 0; i < p.skill_point.size(); i++) {
						if (p.skill_point.get(i).temp.Lv_RQ != -1
								&& p.skill_point.get(i).temp.indexSkillInServer == (id - 1)) {
							sk_temp = p.skill_point.get(i);
							break;
						}
					}
				}
				if (sk_temp != null) {
					if (p.get_vang() < 10_000) {
						Service.send_box_ThongBao_OK(p,
								"Bạn không đủ 10k Beri. Phí học kỹ năng này là 10k Beri!");
						return;
					}
					if (Skill_Template.learn_skill(sk_temp)) {
						p.update_vang(-10_000);
						p.update_money();
						p.send_skill();
						p.update_info_to_all();
						Service.send_box_ThongBao_OK(p, "Học Thành công " + sk_temp.temp.name);
					} else {
						Service.send_box_ThongBao_OK(p,
								"Có lỗi xảy ra khi học skill, hãy báo cho admin fix ngay");
					}
				} else {
					Service.send_box_ThongBao_OK(p, "Có lỗi xảy ra, hãy thử lại");
				}
				break;
			}
		}
	}

	public static void request_learn_new_skill(Player p, Skill_info temp) throws IOException {
		Message m = new Message(-28);
		m.writer().writeByte(0);
		p.write_data_skill(m.writer(), temp);
		p.conn.addmsg(m);
		m.cleanup();
	}

	public static void send_skill_percent(Player p, Skill_info sk_info) throws IOException {
		Message m = new Message(-28);
		m.writer().writeByte(2);
		m.writer().writeShort(sk_info.temp.ID);
		m.writer().writeShort(sk_info.get_percent());
		p.conn.addmsg(m);
		m.cleanup();
	}

	public static void remove_skill(Player p, Skill_info sk_info) throws IOException {
		Message m = new Message(-28);
		m.writer().writeByte(3);
		m.writer().writeShort(sk_info.temp.ID);
		p.conn.addmsg(m);
		m.cleanup();
	}
}
