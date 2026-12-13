package com.eli.toddlertv.helper

import com.eli.toddlertv.helper.SeenProfiles.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeenProfilesTest {
    @Test
    fun namesComeInScreenOrderWithTheSelectedOne() {
        val (names, selected) = SeenProfiles.names(listOf(
            Tile("Who's watching?", false),
            Tile("Access Dad's profile", false),
            Tile("Eli, profile, 2 of 4", true),
            Tile("Eli", false),
            Tile("Mom", false),
            Tile("Add Profile", false),
            Tile("Edit Profiles", false)
        ))
        assertEquals(listOf("Dad", "Eli", "Mom"), names)
        assertEquals(1, selected)
    }

    @Test
    fun otherButtonsAreNotNames() {
        assertNull(SeenProfiles.name("Done"))
        assertNull(SeenProfiles.name("Choose a profile"))
        assertNull(SeenProfiles.name("a|b"))
        assertEquals("Kids", SeenProfiles.name("Profile: Kids"))
        for (name in listOf("Bob", "Tab", "Abby", "Eli 2", "Selected Few")) assertEquals(name, SeenProfiles.name(name))
    }
}
