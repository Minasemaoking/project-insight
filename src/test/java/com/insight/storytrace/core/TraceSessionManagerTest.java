package com.insight.storytrace.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TraceSessionManagerTest {

    private TraceSessionManager sessionManager;

    @BeforeEach
    void setUp() {
        sessionManager = new TraceSessionManager();
    }

    @AfterEach
    void tearDown() {
        sessionManager.clearSession();
    }

    @Test
    void shouldStartAndEndSession() {
        assertFalse(sessionManager.isTracing());

        TraceSession session = sessionManager.startSession("test-trace-id");

        assertTrue(sessionManager.isTracing());
        assertEquals("test-trace-id", session.getTraceId());
        assertEquals(session, sessionManager.getCurrentSession());

        TraceSession endedSession = sessionManager.endSession();

        assertFalse(sessionManager.isTracing());
        assertNotNull(endedSession.getEndTime());
        assertNotNull(endedSession.getTotalDurationMs());
    }

    @Test
    void shouldAddEvents() {
        sessionManager.startSession("test-id");

        StoryEvent event = StoryEvent.builder()
            .type(EventType.HTTP_IN)
            .title("Test Event")
            .summary("Summary")
            .build();

        sessionManager.addEvent(event);

        TraceSession session = sessionManager.getCurrentSession();
        assertEquals(1, session.getEventCount());
        assertEquals("test-id", event.getTraceId());
    }

    @Test
    void shouldManageChapterLevel() {
        sessionManager.startSession("test-id");

        TraceSession session = sessionManager.getCurrentSession();
        assertEquals(0, session.getCurrentLevel());

        sessionManager.enterChapter();
        assertEquals(1, session.getCurrentLevel());

        sessionManager.enterChapter();
        assertEquals(2, session.getCurrentLevel());

        sessionManager.exitChapter();
        assertEquals(1, session.getCurrentLevel());

        sessionManager.exitChapter();
        assertEquals(0, session.getCurrentLevel());
    }

    @Test
    void shouldNotAddEventsWhenNotTracing() {
        assertFalse(sessionManager.isTracing());

        StoryEvent event = StoryEvent.builder()
            .type(EventType.HTTP_IN)
            .title("Test")
            .build();

        // 應該不會拋異常，只是不記錄
        assertDoesNotThrow(() -> sessionManager.addEvent(event));
    }
}
