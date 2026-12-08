package io.miro.shah.core.data.learning

import io.miro.shah.core.data.ProfileRepository
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.profile.SkillSample
import io.miro.shah.core.data.profile.SkillSource
import io.miro.shah.core.data.testing.TestDb
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class RepertoireRepositoryTest {
    private val db = TestDb.create()
    private val repository = RepertoireRepository(db) { 0.90 }

    @After fun close() = db.close()

    @Test fun saveGradeEditAndRemoveKeepExistingData() = runBlocking {
        db.sync().put(KvEntity("existing", "kept"))
        val draft = RepertoireLine(moves = listOf("e2e4", "e7e5", "g1f3"))

        assertTrue(repository.lines.first().isEmpty())
        repository.save(draft)
        val saved = repository.lines.first().single()
        val graded = repository.grade(saved, Rating.AGAIN, 10)
        assertEquals(600_010L, graded.due)
        assertEquals(graded, repository.lines.first().single())

        val profile = ProfileRepository(db) { 20 }.observeSkills(emptyMap()).first()
        val openings = profile.skills.single { it.key.id == "openings" }
        assertEquals(SkillSample(1, 0, 1), openings.evidence[SkillSource.DRILL])

        repository.save(saved.copy(name = "Renamed"))
        val renamed = repository.lines.first().single()
        assertEquals(graded.copy(name = "Renamed"), renamed)
        repository.save(renamed.trimAfter(1))
        assertEquals(0, repository.lines.first().single().reps)
        repository.remove(saved.id)
        assertTrue(repository.lines.first().isEmpty())
        assertEquals("kept", db.sync().get("existing"))
    }

    @Test fun duplicateMoveOrderThrowsDuplicateRepertoireLineException() = runBlocking {
        val first = RepertoireLine(moves = listOf("e2e4", "e7e5", "g1f3"), name = "Open Game")
        repository.save(first)
        val duplicate = RepertoireLine(moves = listOf("e2e4", "e7e5", "g1f3"), name = "Copy")
        try {
            repository.save(duplicate)
            fail("Expected DuplicateRepertoireLineException")
        } catch (_: DuplicateRepertoireLineException) {
            // expected
        }
        // Renaming the same id succeeds.
        repository.save(first.copy(name = "Renamed"))
        assertEquals("Renamed", repository.lines.first().single().name)
    }

    @Test fun lenientDecodeIgnoresUnknownKeysSkipsBadRowsAndNeverDeletesBadData() = runBlocking {
        val badRow = """{"id":"corrupt-row","side":"PURPLE","moves":["e2e4"]}"""
        val illegalMovesRow = """{"id":"illegal-row","side":"WHITE","moves":["e2e5"]}"""
        val goodWithUnknown = """{"id":"good-1","side":"WHITE","moves":["e2e4","e7e5","g1f3"],"name":"Italian","futureField":42,"reps":1,"rating":"GOOD"}"""
        val raw = "[$badRow,$goodWithUnknown,$illegalMovesRow]"
        db.sync().put(KvEntity(RepertoireRepository.KEY, raw))

        // Valid row decodes cleanly despite unknown fields; bad rows are skipped.
        val loaded = repository.lines.first()
        assertEquals(1, loaded.size)
        assertEquals("good-1", loaded.single().id)
        assertEquals("Italian", loaded.single().name)

        // Skill-profile flow succeeds without crashing and sees the valid repertoire drill evidence.
        val profile = ProfileRepository(db) { 20 }.observeSkills(emptyMap()).first()
        val openings = profile.skills.single { it.key.id == "openings" }
        assertEquals(SkillSample(1, 1, 0), openings.evidence[SkillSource.DRILL])

        // Saving/grading/removing valid lines preserves the bad rows verbatim in KV.
        val second = RepertoireLine(id = "good-2", moves = listOf("d2d4", "d7d5"))
        repository.save(second)
        repository.grade(second, Rating.GOOD, 100)
        repository.remove("good-1")

        val storedAfter = db.sync().get(RepertoireRepository.KEY)!!
        assertTrue("bad enum row must never be deleted", storedAfter.contains("corrupt-row") && storedAfter.contains("PURPLE"))
        assertTrue("illegal move row must never be deleted", storedAfter.contains("illegal-row") && storedAfter.contains("e2e5"))
        assertEquals(listOf("good-2"), repository.lines.first().map { it.id })
    }

    @Test fun corruptNonArrayJsonDoesNotBreakFlowsAndIsNeverDeleted() = runBlocking {
        val corrupt = "{not valid json at all"
        db.sync().put(KvEntity(RepertoireRepository.KEY, corrupt))

        assertTrue(repository.lines.first().isEmpty())
        val profile = ProfileRepository(db) { 20 }.observeSkills(emptyMap()).first()
        assertTrue(profile.skills.any { it.key.id == "tactics" })

        try {
            repository.save(RepertoireLine(moves = listOf("e2e4")))
            fail("Expected write refusal on corrupt root")
        } catch (_: IllegalStateException) {
            // expected: never overwrite unreadable data
        }
        assertEquals(corrupt, db.sync().get(RepertoireRepository.KEY))
    }
}
