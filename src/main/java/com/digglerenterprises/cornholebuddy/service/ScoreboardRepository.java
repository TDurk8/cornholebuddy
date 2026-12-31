package com.digglerenterprises.cornholebuddy.service;

import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ScoreboardRepository {
	private final JdbcTemplate jdbcTemplate;

	public ScoreboardRepository(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
		initializeSchema();
	}

	public State getState() {
		return jdbcTemplate.queryForObject(
				"SELECT team_a_score, team_b_score, last_action, updated_at, controlling_device_id, device_last_seen_at "
						+ "FROM scoreboard_state WHERE id = 1",
					(rs, rowNum) -> new State(
							rs.getInt("team_a_score"),
							rs.getInt("team_b_score"),
							rs.getString("last_action"),
							rs.getString("updated_at"),
							rs.getString("controlling_device_id"),
							rs.getString("device_last_seen_at")));
	}

	public void updateScores(int teamAScore, int teamBScore, String lastAction, String updatedAt) {
		jdbcTemplate.update(
				"UPDATE scoreboard_state SET team_a_score = ?, team_b_score = ?, last_action = ?, updated_at = ? WHERE id = 1",
				teamAScore,
				teamBScore,
				lastAction,
				updatedAt);
	}

	public void updateDeviceContact(String deviceId, String lastSeenAt) {
		jdbcTemplate.update(
				"UPDATE scoreboard_state SET controlling_device_id = ?, device_last_seen_at = ? WHERE id = 1",
				deviceId,
				lastSeenAt);
	}

	public boolean hasProcessedEvent(String deviceId, String eventId) {
		Integer count = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM processed_turn_events WHERE device_id = ? AND event_id = ?",
				Integer.class,
				deviceId,
				eventId);
		return count != null && count > 0;
	}

	public long getLastSequence(String deviceId) {
		Long sequence = jdbcTemplate.queryForObject(
				"SELECT COALESCE(MAX(seq_no), 0) FROM processed_turn_events WHERE device_id = ?",
				Long.class,
				deviceId);
		return sequence == null ? 0 : sequence;
	}

	public void recordProcessedEvent(String deviceId, String eventId, long sequence) {
		jdbcTemplate.update(
				"INSERT INTO processed_turn_events (device_id, event_id, seq_no) VALUES (?, ?, ?)",
				deviceId,
				eventId,
				sequence);
	}

	public List<ScorePair> getUndoHistory() {
		return jdbcTemplate.query(
				"SELECT team_a_score, team_b_score FROM undo_history ORDER BY position",
				(rs, rowNum) -> new ScorePair(rs.getInt("team_a_score"), rs.getInt("team_b_score")));
	}

	public void replaceUndoHistory(Iterable<ScorePair> history) {
		jdbcTemplate.update("DELETE FROM undo_history");
		List<Object[]> rows = new ArrayList<>();
		int position = 0;
		for (ScorePair scorePair : history) {
			rows.add(new Object[] { position++, scorePair.teamAScore(), scorePair.teamBScore() });
		}
		jdbcTemplate.batchUpdate(
				"INSERT INTO undo_history (position, team_a_score, team_b_score) VALUES (?, ?, ?)", rows);
	}

	private void initializeSchema() {
		jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS scoreboard_state ("
				+ "id INTEGER PRIMARY KEY, team_a_score INTEGER NOT NULL, team_b_score INTEGER NOT NULL, "
				+ "last_action TEXT NOT NULL, updated_at TEXT NOT NULL, controlling_device_id TEXT, device_last_seen_at TEXT)");
		jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS processed_turn_events ("
				+ "device_id TEXT NOT NULL, event_id TEXT NOT NULL, seq_no INTEGER NOT NULL, "
				+ "PRIMARY KEY (device_id, event_id), UNIQUE (device_id, seq_no))");
		jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS undo_history ("
				+ "position INTEGER PRIMARY KEY, team_a_score INTEGER NOT NULL, team_b_score INTEGER NOT NULL)");
		jdbcTemplate.update("INSERT INTO scoreboard_state (id, team_a_score, team_b_score, last_action, updated_at) "
				+ "VALUES (1, 0, 0, 'NO_ACTION', ?) ON CONFLICT (id) DO NOTHING", java.time.Instant.now().toString());
	}

	public record State(
			int teamAScore,
			int teamBScore,
			String lastAction,
			String updatedAt,
			String controllingDeviceId,
			String deviceLastSeenAt) {
	}

	public record ScorePair(int teamAScore, int teamBScore) {
	}
}