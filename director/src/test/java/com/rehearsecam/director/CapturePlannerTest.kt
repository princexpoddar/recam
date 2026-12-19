package com.rehearsecam.director

import com.rehearsecam.contracts.*
import com.rehearsecam.director.PlanQuestion.*
import org.junit.Assert.*
import org.junit.Test

class CapturePlannerTest {
    private val video = ShotSpec(Profile.DANCE,emptyList(),emptyMap(),true,medium = Medium.VIDEO)
    private val photo = video.copy(medium = Medium.PHOTO)
    private fun ask(text: String, shot: ShotSpec = video, vararg pending: PlanQuestion) =
        CapturePlanner.plan(shot,text,pending.toList(),firstTurn = pending.isEmpty())

    @Test fun gestureCanTriggerACountdownBeforeRecording() {
        val turn = ask("when I show thumb, start after 3 seconds and when palm is shown, stop it")
        assertEquals(VideoStart.THUMB, turn.shot.videoStart)
        assertEquals(3, turn.shot.afterThumbSeconds)
        assertEquals(VideoStop.PALM, turn.shot.videoStop)
        assertTrue(turn.questions.isEmpty())
        assertEquals(0, ask("Thumbs up", turn.shot, START).shot.afterThumbSeconds)
    }

    @Test fun straightforwardBriefDoesNotStartAQuestionnaire() {
        val turn = ask("Film my practice")
        assertTrue(turn.questions.isEmpty())
        assertEquals(VideoStart.MANUAL,turn.shot.videoStart)
        assertEquals(VideoStop.MANUAL,turn.shot.videoStop)
        assertEquals(null,turn.shot.stopAfterSeconds)
    }

    @Test fun onlyAskForMissingContext() {
        val vague = ask("I want to shoot something")
        assertEquals(listOf(MEDIUM,FRAME),vague.questions)
        val photoTurn = CapturePlanner.plan(vague.shot,"photo",vague.questions)
        assertEquals(listOf(FRAME),photoTurn.questions)
        assertTrue(photoTurn.shot.isPhoto)
        val detailed = CapturePlanner.plan(vague.shot,"a warm waist-up photo",vague.questions)
        assertTrue(detailed.questions.isEmpty())
        assertEquals(listOf("torso"),detailed.shot.mustVisible)
        assertEquals("Warm",detailed.shot.look)
    }

    @Test fun unsupportedEndPreservesTheFramingAndAsksForASafeAlternative() {
        val turn = ask("Film my footwork, stop when the song ends")
        assertEquals(listOf("feet"),turn.shot.mustVisible)
        assertEquals(listOf(STOP),turn.questions)
        assertEquals(VideoStop.MANUAL,turn.shot.videoStop)
        val choose = ask("After a duration",turn.shot,STOP)
        assertEquals(listOf(LENGTH),choose.questions)
        val finish = ask("two minutes",choose.shot,LENGTH)
        assertEquals(120,finish.shot.stopAfterSeconds)
        assertEquals(listOf("feet"),finish.shot.mustVisible)
        assertTrue(finish.questions.isEmpty())
    }

    @Test fun unsupportedStartAndEndAreResolvedOneAtATime() {
        val plan = ask("Start when I clap and stop when the music ends")
        assertEquals(listOf(START,STOP),plan.questions)
        val next = CapturePlanner.plan(plan.shot,"When framed",plan.questions)
        assertEquals(VideoStart.FRAMED,next.shot.videoStart)
        assertEquals(listOf(STOP),next.questions)
        val end = CapturePlanner.plan(next.shot,"button only",next.questions)
        assertEquals(VideoStop.MANUAL,end.shot.videoStop)
        assertTrue(end.questions.isEmpty())
    }

    @Test fun distinctTimersSurviveStyleAndFramingEdits() {
        val turn = ask("Start after five seconds and record for 30 seconds")
        assertTrue(turn.questions.isEmpty())
        val result = ask("Make it waist up",turn.shot).shot
        assertEquals(VideoStart.TIMER,result.videoStart)
        assertEquals(5,result.delaySeconds)
        assertEquals(VideoStop.TIMED,result.videoStop)
        assertEquals(30,result.stopAfterSeconds)
        assertEquals(Trigger.MANUAL,result.trigger)
        assertEquals(VideoStop.MANUAL,ask("keep recording",result).shot.videoStop)
    }

    @Test fun guidedDelayAndLengthSupportShortSpokenAnswers() {
        val timer = ask("After a delay",video,START,STOP)
        assertEquals(listOf(DELAY,STOP),timer.questions)
        val end = CapturePlanner.plan(timer.shot,"five",timer.questions)
        assertEquals(5,end.shot.delaySeconds)
        assertEquals(listOf(STOP),end.questions)
        val shot = ask("30",end.shot,STOP).shot
        assertEquals(30,shot.stopAfterSeconds)
        assertEquals(5,shot.delaySeconds)
    }

    @Test fun gesturingIsNeverAnImplicitStop() {
        assertEquals(VideoStop.MANUAL,ask("I show my palm in this dance video").shot.videoStop)
        val enabled = ask("Start on thumbs up and stop when I hold my palm").shot
        assertEquals(VideoStart.THUMB,enabled.videoStart)
        assertEquals(VideoStop.PALM,enabled.videoStop)
        val disabled = ask("Don't stop when I show my palm",enabled).shot
        assertEquals(VideoStop.MANUAL,disabled.videoStop)
        assertEquals(VideoStart.THUMB,disabled.videoStart)
        assertEquals(VideoStop.PALM,ask("Hold palm 3s",video,STOP).shot.videoStop)
    }

    @Test fun invalidDurationsShouldNeverSilentlyCutOffATake() {
        for (text in listOf("0 seconds","61 minutes","10 or 20 seconds or 30 seconds","9999999999999 seconds")) {
            val turn = ask(text,video,LENGTH)
            assertEquals(text,VideoStop.MANUAL,turn.shot.videoStop)
            assertEquals(text,listOf(LENGTH),turn.questions)
        }
    }

    @Test fun photosUseShutterOnly() {
        val result = ask("three warm product photos after five seconds",photo)
        assertEquals(3,result.shot.count)
        assertTrue(result.shot.tracksObject)
        assertEquals(5,result.shot.delaySeconds)
        assertEquals(Trigger.TIMER,result.shot.trigger)
        assertEquals(Trigger.WHEN_READY,ask("When steady",result.shot,SHUTTER).shot.trigger)
        assertEquals(Trigger.MANUAL,ask("On tap",result.shot,SHUTTER).shot.trigger)
        assertTrue(result.questions.isEmpty())
    }

    @Test fun timingDescribedInsideTheSceneIsNotACaptureCommand() {
        for (brief in listOf("I hold a pose for three seconds while dancing", "I open my palm for 5 seconds",
            "Film my practice. Keep my hands in frame when I jump", "My song lasts 30 seconds","Film my dance. I hold a pose for three seconds")) {
            val turn = ask(brief)
            assertEquals(brief,VideoStop.MANUAL,turn.shot.videoStop)
            assertEquals(brief,VideoStart.MANUAL,turn.shot.videoStart)
        }
    }

    @Test fun ambiguousLengthsAndNegationsDoNotEnableAutomation() {
        for (brief in listOf("Record for 10 or 20 seconds", "Record for 5 to 10 seconds", "Film for 1.5 seconds",
            "Record for zero seconds","Stop after a while","Record for 1 minute 30 seconds or 2 minutes")) {
            val turn = ask(brief)
            assertEquals(brief,VideoStop.MANUAL,turn.shot.videoStop)
            assertTrue(brief,turn.questions.isNotEmpty())
        }
        assertEquals(VideoStop.MANUAL,ask("don't record for 5 seconds").shot.videoStop)
        assertEquals(VideoStart.MANUAL,ask("Don't start when I show my thumbs up").shot.videoStart)
    }

    @Test fun skipAndPlainAnswersCanResolveGuidedQuestions() {
        val pending = listOf(FRAME,START,STOP)
        val turn = CapturePlanner.plan(video,"Guide me")
        assertEquals(pending,turn.questions)
        val next = CapturePlanner.plan(video,"not sure",pending)
        assertEquals(listOf(START,STOP),next.questions)
        val end = CapturePlanner.plan(video,"use defaults",next.questions)
        assertTrue(end.questions.isEmpty())
        assertEquals(video,end.shot)
    }

    @Test fun partialPromptsAskOnlyAboutTheMissingPart() {
        assertEquals(listOf(FRAME),ask("I want to make a reel").questions)
        assertEquals(listOf(FRAME),ask("Take a warm photo").questions)
        assertEquals(listOf(STOP),ask("Film my dance until I leave the frame").questions)
        assertEquals(listOf(START),ask("Film my dance when the music starts").questions)
        assertEquals(listOf(STOP),ask("End when the song finishes").questions)
        assertEquals(listOf(LENGTH),ask("Stop after a timer").questions)
        assertEquals(listOf(SHUTTER),ask("Take a product photo when I smile").questions)
        assertEquals(VideoStop.TIMED,ask("Record a 30 second reel").shot.videoStop)
        assertEquals(25,ask("Record for twenty five seconds").shot.stopAfterSeconds)
    }

    @Test fun unrelatedTimingEstimatesAndModelTextNeverSetTriggers() {
        val fake = ShotPlanner.Edit(video.copy(videoStart=VideoStart.THUMB, videoStop=VideoStop.TIMED,stopAfterSeconds=1))
        val shot = CapturePlanner.plan(video.copy(durationS=20),"make it dramatic",suggestion=fake).shot
        assertEquals(VideoStop.MANUAL,shot.videoStop)
        assertEquals(VideoStart.MANUAL,shot.videoStart)
        assertNull(shot.stopAfterSeconds)
    }

    @Test fun freeFormAnswersUseTheCurrentQuestion() {
        assertEquals(listOf("hands"),ask("my hands",video,FRAME).shot.mustVisible)
        assertEquals(listOf("face"),ask("just my face",video,FRAME).shot.mustVisible)
        assertEquals(VideoStop.PALM,ask("my palm",video,STOP).shot.videoStop)
        assertEquals(VideoStop.MANUAL,ask("my palm",video,FRAME).shot.videoStop)
    }

    @Test fun changingTheSubjectOrStyleCanAnswerSeveralQuestions() {
        val turn = ask("Waist up, start when I am in frame and stop after 15 seconds",video,FRAME,START,STOP)
        assertEquals(listOf("torso"),turn.shot.mustVisible)
        assertEquals(VideoStart.FRAMED,turn.shot.videoStart)
        assertEquals(15,turn.shot.stopAfterSeconds)
        assertTrue(turn.questions.isEmpty())
    }
}
