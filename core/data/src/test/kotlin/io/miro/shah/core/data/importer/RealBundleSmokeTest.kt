package io.miro.shah.core.data.importer

import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.testing.TestDb
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in smoke test against a real bundle on this machine (never committed):
 * `SHAH_REAL_BUNDLE=<path to bundle-YYYY-MM-DD.json.gz> ./gradlew :core:data:testDebugUnitTest --tests '*RealBundleSmokeTest*'`.
 * Prints counts only. Skipped when the variable is not set.
 */
class RealBundleSmokeTest {
    @Test fun importsTheRealBundleTwice() = runBlocking {
        val file = System.getenv("SHAH_REAL_BUNDLE")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue("SHAH_REAL_BUNDLE not set", file?.isFile == true)
        val db = TestDb.create()
        try {
            val importer = BundleImporter(db)
            val t0 = System.nanoTime()
            val first = importer.importFile(file!!)
            val ms = (System.nanoTime() - t0) / 1_000_000
            println("first import: status=${first.status} total=${first.totalInBundle} imported=${first.imported} updated=${first.updated} " +
                "skipped=${first.skipped} failed=${first.failed} pendingPgn=${first.pendingPgn} withAnalysis=${first.withAnalysis} " +
                "rejected=${first.rejectedAnalyses} issues=${first.issues.size} timeMs=$ms")
            first.issues.groupBy { it.kind }.forEach { (k, v) -> println("  issues[$k]=${v.size}") }
            val analyses = db.analyses().all()
            println("rows: games=${db.games().count()} analyses=${analyses.size} moves=${db.analyses().moveCount()} moments=${db.analyses().momentCount()} " +
                "pendingAnalyses=${analyses.count { it.status == AnalysisStatus.PENDING_PGN }}")
            val owner = db.analyses().ownerMoves()
            println("owner moves=${owner.size} unsettled=${owner.count { it.state == "UNSETTLED" }} forced=${owner.count { it.state == "FORCED" }}")
            val summary = ProfileAggregates.summary(db.games().all(), analyses, owner)
            println("profile: games=${summary.games} analysedGames(ready)=${summary.analysedGames} accuracyPoints=${summary.accuracyTrend.size}")

            val second = importer.importFile(file!!)
            println("re-import: status=${second.status} imported=${second.imported} updated=${second.updated} skipped=${second.skipped} failed=${second.failed}")
            assertEquals(ImportReport.Status.OK, first.status)
            assertEquals(0, second.imported)
            assertEquals(first.totalInBundle!! - first.failed, second.skipped)
        } finally {
            db.close()
        }
    }
}
