package io.miro.shah.feature.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.isArabicUi
import kotlinx.coroutines.CancellationException
import io.miro.shah.feature.repertoire.repertoireLines
import androidx.compose.material3.TextButton

@Composable
internal fun OpeningLibraryLink(open: () -> Unit) {
    ShahListRow(
        stringResource(R.string.opening_library_title),
        summary = stringResource(R.string.opening_library_summary),
        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding),
        leadingIcon = ShahIcons.BookOpen,
        onClick = open,
    )
}

@Composable
internal fun OpeningLibraryScreen(
    repository: CourseRepository, onBack: () -> Unit, openLesson: (String) -> Unit,
    saveLine: (io.miro.shah.core.data.learning.RepertoireLine) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<Result<Catalog>?>(null, repository, attempt) {
        value = null
        value = try {
            Result.success(repository.catalog())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    val catalog = result?.getOrNull()
    val courses = catalog?.map?.openingLibrary?.courses.orEmpty()
    val arabic = isArabicUi()

    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(stringResource(R.string.opening_library_title), onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.lg),
        ) {
            when {
                result == null -> SkeletonCard(Modifier.fillMaxWidth())
                courses.isEmpty() || courses.any { course -> course.lessons.any { catalog?.lesson(it.id) == null } } ->
                    ErrorState(stringResource(R.string.learn_error_title), stringResource(R.string.learn_error_body), { attempt++ })
                else -> courses.forEach { course ->
                    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                        Text(
                            course.title.get(arabic),
                            style = ShahTheme.type.title,
                            color = ShahTheme.colors.textPrimary,
                            modifier = Modifier.semantics { heading() },
                        )
                        course.lessons.forEach { lesson ->
                            ShahListRow(
                                lesson.title.get(arabic),
                                summary = catalog?.lesson(lesson.id)?.goal?.get(arabic),
                                leadingIcon = ShahIcons.BookOpen,
                                onClick = { openLesson(lesson.id) },
                            )
                            val line = remember(catalog, lesson.id, arabic) {
                                catalog?.lesson(lesson.id)?.repertoireLines(arabic)?.values?.firstOrNull()
                            }
                            line?.let { TextButton({ saveLine(it) }) { Text(stringResource(R.string.rep_save)) } }
                        }
                    }
                }
            }
        }
    }
}
