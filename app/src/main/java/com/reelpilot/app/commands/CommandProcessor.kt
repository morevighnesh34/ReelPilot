package com.reelpilot.app.commands

import java.util.Locale

enum class Command(val title: String, val action: String) {
    NEXT("Next / Down", "Next video: swipe up"),
    PREVIOUS("Previous / Up", "Previous video: swipe down"),
    BACK("Back", "Android Back"),
    SCROLL_PAUSE("Pause scrolling", "Pause automatic scrolling"),
    SCROLL_RESUME("Resume scrolling", "Resume paused scrolling"),
    STOP("Stop", "Stop scrolling and microphone"),
    VIDEO_PLAY("Play video", "Play through media-session or exposed accessibility controls"),
    VIDEO_PAUSE("Pause video", "Pause playback independently; hold automatic scrolling by default"),
    SPEED_UP("Faster", "Reduce the interval by 3 seconds"),
    SPEED_DOWN("Slower", "Increase the interval by 3 seconds"),
    AUTO_SCROLL_ON("Auto scroll on", "Enable timed scrolling"),
    AUTO_SCROLL_OFF("Auto scroll off", "Disable timed scrolling")
}

/** Exact normalized aliases intentionally reject sentences containing multiple commands. */
class CommandProcessor {
    fun normalize(phrase: String): String = phrase.lowercase(Locale.ROOT)
        .replace(punctuation, " ")
        .trim().replace(whitespace, " ")

    fun parse(phrase: String): Command? {
        val normalized = normalize(phrase)
        return aliases[normalized] ?: aliases[normalized
            .removePrefix("please ").removeSuffix(" please")]
    }

    companion object {
        private val punctuation = Regex("[^a-z0-9\\s]")
        private val whitespace = Regex("\\s+")
        val aliases: Map<String, Command> = buildMap {
            fun add(command: Command, vararg phrases: String) = phrases.forEach { put(it, command) }
            add(Command.NEXT, "next", "down", "scroll down", "swipe up", "next reel", "next video",
                "go next", "go down", "go to next video", "go to the next video", "go to next reel", "scroll next")
            add(Command.PREVIOUS, "previous", "up", "scroll up", "swipe down", "previous reel",
                "previous video", "go up", "go to previous video", "go to the previous video", "go previous", "last video")
            add(Command.BACK, "back", "go back", "android back", "go backwards")
            add(Command.SCROLL_PAUSE, "pause", "pause scrolling", "pause auto scroll", "pause auto scrolling", "paws", "paws scrolling")
            add(Command.SCROLL_RESUME, "resume", "resume scrolling", "resume auto scroll", "continue scrolling", "continue")
            add(Command.STOP, "stop", "stop listening", "stop everything", "stop reel pilot", "stop reelpilot")
            add(Command.VIDEO_PLAY, "play", "play video", "play the video", "start playback", "play reel", "resume video", "resume reel")
            add(Command.VIDEO_PAUSE, "pause video", "pause reel", "pause the video", "pause the reel", "stop playback")
            add(Command.SPEED_UP, "faster", "scroll faster", "speed up", "increase speed", "quicker")
            add(Command.SPEED_DOWN, "slower", "scroll slower", "slow down", "decrease speed")
            add(Command.AUTO_SCROLL_ON, "auto scroll", "auto scroll on", "auto scrolling on", "turn on auto scroll",
                "enable auto scroll", "start auto scroll", "start scrolling", "automatic scroll on", "autoscroll on")
            add(Command.AUTO_SCROLL_OFF, "auto scroll off", "auto scrolling off", "turn off auto scroll",
                "disable auto scroll", "stop auto scroll", "stop scrolling", "automatic scroll off", "autoscroll off")
        }
    }
}
