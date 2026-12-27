package com.reelpilot.app.speech

import com.reelpilot.app.commands.Command
import org.junit.Assert.*
import org.junit.Test

class UtteranceCommandGateTest {
    @Test fun stableHighConfidencePartialCommitsOnce() {
        val gate = UtteranceCommandGate()
        assertNull(gate.partial("Next", 0.95f, 0, true))
        assertEquals(Command.NEXT, gate.partial("next", 0.95f, 80, true))
        assertNull(gate.partial("next", 0.95f, 200, true))
        assertNull(gate.final("next video"))
    }
    @Test fun missingLowOrInvalidConfidenceRequiresFinal() {
        for (confidence in listOf(null, -1f, 0.8f, Float.NaN)) {
            val gate = UtteranceCommandGate()
            assertNull(gate.partial("next", confidence, 0, true))
            assertNull(gate.partial("next", confidence, 500, true))
            assertEquals(Command.NEXT, gate.final("next"))
        }
    }
    @Test fun unstablePartialsResetTheStabilityWindow() {
        val gate = UtteranceCommandGate()
        gate.partial("next", 0.99f, 0, true)
        gate.partial("previous", 0.99f, 100, true)
        assertNull(gate.partial("next", 0.99f, 150, true))
        assertNull(gate.partial("next", 0.99f, 170, true))
        assertEquals(Command.NEXT, gate.partial("next", 0.99f, 230, true))
    }
    @Test fun ambiguousPrefixCommandsNeverExecuteFromPartials() {
        listOf("pause", "resume", "stop", "auto scroll", "auto scroll off", "play", "pause video").forEach { phrase ->
            val gate = UtteranceCommandGate()
            assertNull(gate.partial(phrase, 0.99f, 0, true))
            assertNull(gate.partial(phrase, 0.99f, 200, true))
        }
        assertEquals(Command.VIDEO_PAUSE, UtteranceCommandGate().final("Pause Reel"))
    }
    @Test fun disablingFastModeRetainsFinalOnlyBehavior() {
        val gate = UtteranceCommandGate()
        gate.partial("back", 1f, 0, false)
        assertNull(gate.partial("back", 1f, 100, false))
        assertEquals(Command.BACK, gate.final("go back"))
    }
    @Test fun finalDisagreementCannotRunASecondCommand() {
        val gate = UtteranceCommandGate()
        gate.partial("next", 1f, 0, true); gate.partial("next", 1f, 100, true)
        assertNull(gate.final("previous"))
    }
    @Test fun unknownOrMultipleFinalCommandsExecuteNothing() {
        assertNull(UtteranceCommandGate().final("next and previous"))
        val gate = UtteranceCommandGate()
        assertNull(gate.final("unknown")); assertNull(gate.final("next"))
    }
}
