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
}
