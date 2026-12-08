package io.miro.shah.feature.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.core.data.learning.LessonProgressRepository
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
    repository: CourseRepository, progressRepository: LessonProgressRepository, courseId: String?,
    onBack: () -> Unit, openCourse: (String) -> Unit, openLesson: (String) -> Unit,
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
    val course = courses.firstOrNull { it.id == courseId }
    val progressFlow = remember(progressRepository) { progressRepository.observe() }
    val progress by progressFlow.collectAsStateWithLifecycle(emptyMap())
    val arabic = isArabicUi()

    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(course?.title?.get(arabic) ?: stringResource(R.string.opening_library_title), onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.lg),
        ) {
            when {
                result == null -> SkeletonCard(Modifier.fillMaxWidth())
                courses.isEmpty() || (courseId != null && course == null) ->
                    ErrorState(stringResource(R.string.learn_error_title), stringResource(R.string.learn_error_body), { attempt++ })
                course == null -> courses.forEach { item ->
                    val done = item.lessons.count { progress[it.id]?.done == true }
                    ShahListRow(
                        item.title.get(arabic),
                        summary = stringResource(R.string.opening_course_progress, done, item.lessons.size),
                        leadingIcon = ShahIcons.BookOpen,
                        onClick = { openCourse(item.id) },
                    )
                }
                else -> {
                    val done = course.lessons.count { progress[it.id]?.done == true }
                    Text(
                        stringResource(R.string.opening_course_progress, done, course.lessons.size),
                        color = ShahTheme.colors.textPrimary,
                    )
                    LinearProgressIndicator(
                        progress = { if (course.lessons.isEmpty()) 0f else done.toFloat() / course.lessons.size },
                        modifier = Modifier.fillMaxWidth(),
                        color = ShahTheme.colors.primary,
                        trackColor = ShahTheme.colors.progressTrack,
                        gapSize = 0.dp, drawStopIndicator = {},
                    )
                    course.lessons.forEachIndexed { index, lesson ->
                        val saved = progress[lesson.id]
                        val status = stringResource(when {
                            saved?.done == true -> R.string.opening_course_done
                            saved?.started == true -> R.string.opening_course_started
                            else -> R.string.opening_course_new
                        })
                        val goal = catalog?.lesson(lesson.id)?.goal?.get(arabic).orEmpty()
                        ShahListRow(
                            stringResource(R.string.opening_course_lesson, index + 1, lesson.title.get(arabic)),
                            summary = listOf(status, goal).filter { it.isNotBlank() }.joinToString("\n"),
                            leadingIcon = ShahIcons.BookOpen,
                            onClick = { openLesson(lesson.id) },
                        )
                    }
                }
            }
        }
    }
}
