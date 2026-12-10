package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.daumjari.account.Account;
import com.daumjari.account.Role;

/**
 * 모임 회원 내보내기: 생성자만 회원을 내보낼 수 있고(자기 자신·남의 모임 불가), 내보낸 회원은 다시 가입할 수 없다.
 * 생성자는 내보낸 회원 목록을 보고 다시 허용할 수 있으며, 허용하면 다시 가입할 수 있다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ClubMemberRemovalApiTests extends ApiTestSupport {

	@Autowired
	JdbcTemplate jdbc;

	Account creator;

	Account member;

	Account manager;

	MockHttpSession creatorSession;

	MockHttpSession memberSession;

	MockHttpSession managerSession;

	long club;

	@BeforeEach
	void setUp() throws Exception {
		creator = newAccount("rm-creator", Role.PARTICIPANT);
		member = newAccount("rm-member", Role.PARTICIPANT);
		manager = newAccount("rm-manager", Role.PARTICIPANT);
		creatorSession = login(creator);
		memberSession = login(member);
		managerSession = login(manager);
		club = ClubFixtures.approvedClub(this, creatorSession, login(newAccount("rm-op", Role.OPERATOR)),
				"내보내기 " + UUID.randomUUID().toString().substring(0, 6));
		join(memberSession).andExpect(status().isOk());
		join(managerSession).andExpect(status().isOk());
		mockMvc.perform(withXsrf(put("/api/clubs/{id}/managers/{a}", club, manager.getId()), creatorSession))
			.andExpect(status().isOk());
	}

	@Test
	void creatorRemovesAMemberWhoThenCannotRejoinUntilAllowedAgain() throws Exception {
		remove(creatorSession, member).andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from club_member where club_id = ? and account_id = ?", Integer.class,
				club, member.getId())).isZero();
		mockMvc.perform(get("/api/clubs/{id}", club).session(memberSession))
			.andExpect(jsonPath("$.joined").value(false))
			.andExpect(jsonPath("$.canJoin").value(false))
			.andExpect(jsonPath("$.banned").value(true));
		join(memberSession).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CLUB_BANNED"));
		mockMvc.perform(get("/api/clubs/{id}/boards/board/posts", club).session(memberSession)).andExpect(status().isForbidden());

		mockMvc.perform(get("/api/clubs/{id}/bans", club).session(creatorSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].accountId").value(member.getId()))
			.andExpect(jsonPath("$[0].label").exists());

		mockMvc.perform(withXsrf(delete("/api/clubs/{id}/bans/{a}", club, member.getId()), creatorSession))
			.andExpect(status().isNoContent());
		mockMvc.perform(withXsrf(delete("/api/clubs/{id}/bans/{a}", club, member.getId()), creatorSession))
			.andExpect(status().isNotFound());
		join(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.joined").value(true));
	}

	@Test
	void onlyTheCreatorRemovesAndNeverThemselvesOrNonMembers() throws Exception {
		remove(managerSession, member).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_CLUB_CREATOR"));
		remove(memberSession, manager).andExpect(status().isForbidden());
		mockMvc.perform(get("/api/clubs/{id}/bans", club).session(managerSession)).andExpect(status().isForbidden());
		remove(creatorSession, creator).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CREATOR_CANNOT_BE_REMOVED"));
		Account outsider = newAccount("rm-outsider", Role.PARTICIPANT);
		remove(creatorSession, outsider).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLUB_MEMBER_NOT_FOUND"));

		// 모임 운영자도 내보낼 수 있다 (역할째 빠진다)
		remove(creatorSession, manager).andExpect(status().isNoContent());
		mockMvc.perform(get("/api/clubs/{id}/members", club).session(creatorSession))
			.andExpect(jsonPath("$.length()").value(2));
	}

	private ResultActions remove(MockHttpSession session, Account target) throws Exception {
		return mockMvc.perform(withXsrf(delete("/api/clubs/{id}/members/{a}", club, target.getId()), session));
	}

	private ResultActions join(MockHttpSession session) throws Exception {
		return mockMvc.perform(withXsrf(post("/api/clubs/{id}/join", club), session));
	}

}
