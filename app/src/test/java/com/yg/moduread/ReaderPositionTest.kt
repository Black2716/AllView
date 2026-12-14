package com.yg.moduread

import com.yg.moduread.ui.ReaderPosition
import com.yg.moduread.ui.readerPositionForRestore
import com.yg.moduread.ui.readerPositionOwnerMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPositionTest {

    @Test
    fun tabReturnUsesTheLatestSlideAndOffsetInsteadOfTheOldDocumentPosition() {
        assertEquals(
            ReaderPosition(2, 73),
            readerPositionForRestore(ReaderPosition(2, 73), ReaderPosition(0, 0), 4)
        )
    }

    @Test
    fun textSessionPositionDoesNotGetAnotherTitleOffsetOnEveryTabReturn() {
        var saved = ReaderPosition(5, 37)
        repeat(10) {
            saved = requireNotNull(readerPositionForRestore(saved, ReaderPosition(1, 0), 20))
        }
        assertEquals(ReaderPosition(5, 37), saved)
    }

    @Test
    fun firstOpenUsesTheAlreadyMappedDocumentPosition() {
        assertEquals(
            ReaderPosition(3, 29),
            readerPositionForRestore(null, ReaderPosition(3, 29), 8)
        )
    }

    @Test
    fun zeroPositionIsARealSavedPositionNotAMissingValue() {
        assertEquals(
            ReaderPosition(0, 0),
            readerPositionForRestore(ReaderPosition(0, 0), ReaderPosition(4, 99), 8)
        )
    }

    @Test
    fun outOfRangeCoordinatesAreClampedToTheCurrentList() {
        assertEquals(
            ReaderPosition(2, 0),
            readerPositionForRestore(ReaderPosition(100, -1), null, 2)
        )
        assertEquals(
            ReaderPosition(0, 7),
            readerPositionForRestore(ReaderPosition(-5, 7), null, 2)
        )
    }

    @Test
    fun noItemsOrNoPositionCannotBeRestored() {
        assertNull(readerPositionForRestore(ReaderPosition(0, 0), null, -1))
        assertNull(readerPositionForRestore(null, null, 5))
        assertEquals(ReaderPosition(0, 0), readerPositionForRestore(null, ReaderPosition(0, 0), 0))
    }

    @Test
    fun aPreviousTabCannotReportItsPositionToTheNewTab() {
        assertFalse(readerPositionOwnerMatches(1L, "content://a", 2L, "content://b"))
        assertFalse(readerPositionOwnerMatches(1L, "content://a", 1L, "content://b"))
        assertTrue(readerPositionOwnerMatches(2L, "content://b", 2L, "content://b"))
    }

    @Test
    fun twoSessionsOfTheSameDocumentStillHaveDifferentPositionOwners() {
        assertFalse(readerPositionOwnerMatches(1L, "content://a", 2L, "content://a"))
    }

    @Test
    fun homeAndLoadingSessionsCannotOwnAPosition() {
        assertFalse(readerPositionOwnerMatches(null, null, null, null))
        assertFalse(readerPositionOwnerMatches(1L, null, 1L, null))
        assertFalse(readerPositionOwnerMatches(1L, "content://a", null, null))
    }
}
