package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.route.Roundabout
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.Turns
import org.junit.Assert.assertEquals
import org.junit.Test

class TurnsTest {
    /** North 100 m, with a point every 5 m: index i is i × 5 m along. */
    private val straight = (0..20).map { at(0.0, it * 5.0) }

    /** North 50 m, then east 50 m: the corner is index 10. */
    private val corner = (0..10).map { at(0.0, it * 5.0) } + (1..10).map { at(it * 5.0, 50.0) }

    /** North 50 m, a jog 5 m east, then north again: the jog's ends are indices 10 and 11. */
    private val jog = (0..10).map { at(0.0, it * 5.0) } + (0..10).map { at(5.0, 50.0 + it * 5.0) }

    @Test
    fun keepsATurnWhereTheRouteTurns() {
        val turns = listOf(Turn(10, TurnCode.RIGHT, "Kade"))
        assertEquals(turns, Turns.tidy(corner, turns))
    }

    @Test
    fun dropsASlightTurnWhereTheRouteRunsStraightOn() {
        assertEquals(emptyList<Turn>(), Turns.tidy(straight, listOf(Turn(10, TurnCode.SLIGHT_LEFT, ""))))
        assertEquals(emptyList<Turn>(), Turns.tidy(straight, listOf(Turn(10, TurnCode.RIGHT, ""))))
    }

    @Test
    fun aLeftAndARightAFewMetresApartThatCancelOutAreNoTurn() {
        // A crossing offset by 5 m: the walker goes on straight.
        val turns = listOf(Turn(10, TurnCode.RIGHT, "Kalverstraat"), Turn(11, TurnCode.LEFT, "Heiligeweg"))
        assertEquals(emptyList<Turn>(), Turns.tidy(jog, turns))
    }

    @Test
    fun twoTurnsAFewMetresApartThatAddUpAreOneTurnIntoTheSecondStreet() {
        // North, a few metres east, then east for good: one right turn.
        val points = (0..10).map { at(0.0, it * 5.0) } + listOf(at(3.0, 54.0)) + (1..10).map { at(3.0 + it * 5.0, 54.0) }
        val turns = listOf(Turn(10, TurnCode.SLIGHT_RIGHT, ""), Turn(11, TurnCode.SLIGHT_RIGHT, "Kade"))
        assertEquals(listOf(Turn(10, TurnCode.RIGHT, "Kade")), Turns.tidy(points, turns))
    }

    @Test
    fun keepsRoundaboutsUTurnsAndTheArrivalEvenStraightOn() {
        val turns = listOf(
            Turn(5, TurnCode.STRAIGHT, "Exit 2", Roundabout(2)),
            Turn(10, TurnCode.U_TURN, ""),
            Turn(20, TurnCode.ARRIVE, ""),
        )
        assertEquals(turns, Turns.tidy(straight, turns))
    }

    @Test
    fun keepsATurnTooCloseToTheStartToMeasure() {
        val turns = listOf(Turn(0, TurnCode.SLIGHT_RIGHT, ""))
        assertEquals(turns, Turns.tidy(straight, turns))
    }

    @Test
    fun aJogNextToARoundaboutIsStillTheRoundabout() {
        val ring = Turn(10, TurnCode.STRAIGHT, "Exit 1", Roundabout(1))
        assertEquals(listOf(ring), Turns.tidy(jog, listOf(ring, Turn(11, TurnCode.LEFT, ""))))
    }
}
