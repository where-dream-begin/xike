package com.tomato.clock.domain.chat

import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.podcast.PodcastChapter
import com.tomato.clock.domain.podcast.PodcastLine
import com.tomato.clock.domain.podcast.PodcastScript
import com.tomato.clock.domain.podcast.PodcastSpeakerRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChatReplayCodecTest {
    @Test fun lectureSnapshotRoundTrips() {
        val lesson = LectureLesson(
            title = "导数入门", subject = "数学", originalText = "求 f(x)=x^2 的导数",
            problem = LectureProblem(normalizedText = "求 f(x)=x^2 的导数", answer = "2x"),
            createdAt = 123L
        )
        val json = ChatReplayCodec.encodeLecture(lesson)
        val back = ChatReplayCodec.decodeLecture(json)
        assertNotNull(back)
        assertEquals("导数入门", back!!.title)
        assertEquals("2x", back.problem.answer)
        assertEquals(123L, back.createdAt)
        assertNull(ChatReplayCodec.decodeLecture("not-json"))
    }

    @Test fun podcastDialogueSnapshotRoundTrips() {
        val script = PodcastScript(
            title = "双人聊导数", summary = "一男一女",
            chapters = listOf(PodcastChapter("开场", "女：你好。", listOf(PodcastLine(PodcastSpeakerRole.FEMALE, "你好。"), PodcastLine(PodcastSpeakerRole.MALE, "今天聊导数。")))),
            generatedAt = 42L
        )
        val back = ChatReplayCodec.decodePodcast(ChatReplayCodec.encodePodcast(script))
        assertNotNull(back)
        assertEquals(script.title, back!!.title)
        assertEquals(2, back.chapters[0].lines.size)
        assertEquals(PodcastSpeakerRole.MALE, back.chapters[0].lines[1].speaker)
        assertEquals(42L, back.generatedAt)
        assertEquals("▶ 再听一次播客", ChatReplayCodec.buttonLabel(ChatReplayKind.PODCAST))
    }
}
