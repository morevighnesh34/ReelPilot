package com.reelpilot.app.commands

import org.junit.Assert.*
import org.junit.Test

class CommandProcessorTest {
    private val processor = CommandProcessor()
    @Test fun everyAliasMapsToItsTypedCommand() {
        CommandProcessor.aliases.forEach { (alias, command) -> assertEquals(alias, command, processor.parse(alias)) }
    }
    @Test fun coreCommandsAreComplete() {
        val expected = mapOf("Up" to Command.PREVIOUS, "Down" to Command.NEXT, "Next" to Command.NEXT,
            "Previous" to Command.PREVIOUS, "Back" to Command.BACK, "Pause" to Command.SCROLL_PAUSE,
            "Resume" to Command.SCROLL_RESUME, "Stop" to Command.STOP, "Play" to Command.VIDEO_PLAY,
            "Faster" to Command.SPEED_UP, "Slower" to Command.SPEED_DOWN,
            "Auto Scroll On" to Command.AUTO_SCROLL_ON, "Auto Scroll Off" to Command.AUTO_SCROLL_OFF)
        expected.forEach { (phrase, command) -> assertEquals(command, processor.parse(phrase)) }
    }
    @Test fun normalizesCaseWhitespaceAndPunctuation() {
        assertEquals(Command.NEXT, processor.parse("  PLEASE   Go to the NEXT video!  "))
        assertEquals(Command.AUTO_SCROLL_OFF, processor.parse("Auto-scroll OFF, please."))
        assertEquals("scroll down", processor.normalize(" SCROLL\n\tDOWN! "))
    }
    @Test fun naturalVariations() {
        assertEquals(Command.NEXT, processor.parse("Go to next video"))
        assertEquals(Command.NEXT, processor.parse("Scroll down"))
        assertEquals(Command.PREVIOUS, processor.parse("Previous video"))
        assertEquals(Command.SCROLL_PAUSE, processor.parse("Pause scrolling"))
        assertEquals(Command.SCROLL_RESUME, processor.parse("Resume scrolling"))
        assertEquals(Command.BACK, processor.parse("Go back"))
    }
    @Test fun commonRecognitionMistakes() {
        assertEquals(Command.SCROLL_PAUSE, processor.parse("paws"))
        assertEquals(Command.AUTO_SCROLL_ON, processor.parse("autoscroll on"))
    }
    @Test fun offAndStopRemainDifferent() {
        assertEquals(Command.AUTO_SCROLL_OFF, processor.parse("stop auto scroll"))
        assertEquals(Command.STOP, processor.parse("stop listening"))
        assertEquals(Command.SCROLL_PAUSE, processor.parse("pause"))
        assertEquals(Command.VIDEO_PLAY, processor.parse("play"))
    }
    @Test fun unknownAndMultipleCommandsAreRejected() {
        listOf("", "hello", "next and back", "next previous", "don't scroll down", "auto scroll on then off",
            "back to next video", "please do not stop").forEach { assertNull(it, processor.parse(it)) }
    }
    @Test fun playbackCommandsRemainIndependentFromScrollCommands() {
        listOf("pause reel", "pause video").forEach { assertEquals(Command.VIDEO_PAUSE, processor.parse(it)) }
        listOf("play reel", "play video", "resume video").forEach { assertEquals(Command.VIDEO_PLAY, processor.parse(it)) }
        assertEquals(Command.SCROLL_PAUSE, processor.parse("pause"))
        assertEquals(Command.SCROLL_RESUME, processor.parse("resume scrolling"))
    }
}
