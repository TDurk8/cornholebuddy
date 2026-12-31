package com.digglerenterprises.cornholebuddy.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class TurnControllerTests {
	@Autowired
	private MockMvc mockMvc;

	@Test
	void servesScoreboardAndAcceptsTeamTurn() throws Exception {
		mockMvc.perform(get("/tv.html?court=1"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));

		mockMvc.perform(post("/api/turns")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"deviceId":"board-test","eventId":"board-test-1","seqNo":1,"action":"TEAM_A_TURN"}
							"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.teamAScore").value(1));

		mockMvc.perform(get("/api/courts/court-1/state"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.teamAScore").value(1))
				.andExpect(jsonPath("$.teamBScore").value(0));

		mockMvc.perform(post("/api/devices/heartbeat")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"deviceId":"board-test"}
							"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.controllingDeviceId").value("board-test"))
				.andExpect(jsonPath("$.deviceConnected").value(true));
	}
}