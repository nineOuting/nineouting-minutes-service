package com.nineouting.backend.minutes;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 회의록 보기 권한, 양식 선택, 내용 저장·수정 기록, 태그 */
class MinutesEditTest extends ApiTestSupport {

    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 20, 14, 0);

    private Long writer;
    private Long attendee;
    private Long folderMember;
    private Long outsider;
    private Long folderId;

    @BeforeEach
    void setUp() {
        writer = newId();
        attendee = newId();
        folderMember = newId();
        outsider = newId();
        folderId = folder(newId(), "기획", writer, attendee, folderMember);
    }

    @Test
    void 회의가_끝나기_전에는_준비_중이고_폴더_멤버는_확정_전에도_본다() throws Exception {
        Long meetingId = newId();
        call(writer, get("/api/meetings/" + meetingId + "/minutes"), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MINUTES_NOT_READY"));

        Long minutesId = finishMeeting(meetingId, folderId, "주간 회의", START, writer, writer, attendee);

        call(attendee, get("/api/minutes/" + minutesId), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WRITING"))
                .andExpect(jsonPath("$.data.meetingStartAt").value("2026-10-20T14:00:00"))
                .andExpect(jsonPath("$.data.writer.name").value("user" + writer))
                .andExpect(jsonPath("$.data.attendees[*].userId", contains(writer.intValue(), attendee.intValue())))
                .andExpect(jsonPath("$.data.sections.length()").value(0));
        // REQ-053. 본인이 속한 폴더의 회의록이면 참석하지 않았고 확정 전이어도 볼 수 있다
        call(folderMember, get("/api/minutes/" + minutesId), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WRITING"));
        call(outsider, get("/api/minutes/" + minutesId), null)
                .andExpect(jsonPath("$.code").value("FOLDER_ACCESS_DENIED"));
    }

    @Test
    void 탈퇴하면_내가_작성자인_회의록만_모두_지워진다() throws Exception {
        Long mine = finishMeeting(newId(), folderId, "내 회의", START, writer, writer, attendee);
        writeContent(mine, writer, "내용");
        Long othersMeeting = newId();
        Long others = finishMeeting(othersMeeting, folderId, "다른 사람 회의", START, attendee, attendee, writer);

        call(writer, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/minutes/mine"), null)
                .andExpect(status().isOk());

        call(attendee, get("/api/minutes/" + mine), null).andExpect(status().isNotFound());
        call(attendee, get("/api/minutes/" + others), null).andExpect(status().isOk());
    }

    @Test
    void 같은_회의의_마무리를_두_번_받아도_회의록은_하나다() throws Exception {
        Long meetingId = newId();
        Long first = finishMeeting(meetingId, folderId, "회의", START, writer, writer);
        Long second = finishMeeting(meetingId, folderId, "회의", START, writer, writer);

        org.assertj.core.api.Assertions.assertThat(second).isEqualTo(first);
    }

    @Test
    void 작성자가_양식을_고르면_칸이_생기고_저장할_때마다_기록이_남는다() throws Exception {
        Long minutesId = finishMeeting(newId(), folderId, "회의", START, writer, writer, attendee);

        call(attendee, put("/api/minutes/" + minutesId + "/template"), "{\"templateId\":1}")
                .andExpect(jsonPath("$.code").value("NOT_MINUTES_WRITER"));
        Long firstSection = id(call(writer, put("/api/minutes/" + minutesId + "/template"), "{\"templateId\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.templateId").value(1))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.sections[*].title", contains("안건별 논의", "결정 사항", "미결 안건", "할 일"))),
                "$.data.sections[0].sectionId");

        // 첫 칸은 고치고, 새 칸을 더하고, 나머지는 지운다
        String body = """
                {"version":1,"sections":[
                  {"sectionId":%d,"title":"안건별 논의","content":"배포 일정을 논의했다"},
                  {"title":"참고","content":"자료 링크"}]}""".formatted(firstSection);
        call(writer, put("/api/minutes/" + minutesId + "/sections"), body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.sections[0].sectionId").value(firstSection))
                .andExpect(jsonPath("$.data.sections[0].content").value("배포 일정을 논의했다"))
                .andExpect(jsonPath("$.data.sections[1].title").value("참고"))
                .andExpect(jsonPath("$.data.sections.length()").value(2));

        call(writer, put("/api/minutes/" + minutesId + "/sections"), body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MINUTES_VERSION_CONFLICT"));
        call(attendee, put("/api/minutes/" + minutesId + "/sections"), body.replace("\"version\":1", "\"version\":2"))
                .andExpect(jsonPath("$.code").value("NOT_MINUTES_WRITER"));
        call(attendee, get("/api/minutes/" + minutesId + "/revisions"), null)
                .andExpect(jsonPath("$.data[*].version", contains(2, 1)))
                .andExpect(jsonPath("$.data[0].editor.name").value("user" + writer))
                .andExpect(jsonPath("$.data[0].afterConfirm").value(false));
        // QA 154 작성 완료 전에는 작성자만 내용을 본다. 다른 폴더 멤버는 상태만 본다
        call(attendee, get("/api/minutes/" + minutesId), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WRITING"))
                .andExpect(jsonPath("$.data.sections.length()").value(0));
        call(writer, get("/api/minutes/" + minutesId), null)
                .andExpect(jsonPath("$.data.sections.length()").value(2));
    }

    @Test
    void 공유한_뒤에도_작성자는_양식을_바꿀_수_있다() throws Exception {
        Long minutesId = finishMeeting(newId(), folderId, "회의", START, writer, writer, attendee);
        writeContent(minutesId, writer, "내용");
        call(writer, post("/api/minutes/" + minutesId + "/review-request"), null).andExpect(status().isOk());

        // QA 63 검토 중, 확정 뒤에도 바꾼다. 상태는 그대로다
        call(writer, put("/api/minutes/" + minutesId + "/template"), "{\"templateId\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVIEWING"));
        call(attendee, put("/api/minutes/" + minutesId + "/template"), "{\"templateId\":1}")
                .andExpect(jsonPath("$.code").value("NOT_MINUTES_WRITER"));
        call(writer, put("/api/minutes/" + minutesId + "/template"), "{\"templateId\":999999}")
                .andExpect(status().isNotFound());
    }


    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get("/api/minutes/1")).andExpect(status().isUnauthorized());
    }
}
