package app.sideline.radio.ui.components

import androidx.compose.runtime.compositionLocalOf
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.schoolColors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Each school's color by its school id ([app.sideline.radio.data.Side.schoolId]), which gives a wash its away side's
 * color where no crew of that school does: pass it to [matchupWash]. The mini player's colors read it too. The shell
 * provides it from [schoolColorsOf]; empty until a school list is read.
 */
val LocalSchoolColors = compositionLocalOf<Map<Int, ArgbColor>> { emptyMap() }

/**
 * Each school's color by its school id from [schoolList], the school list as this process holds it (ContentApi's, the
 * HTTP cache's copy or one fetched since), so it sends no request of its own. Worked out on [defaultDispatcher].
 */
fun schoolColorsOf(schoolList: Flow<List<Source>?>, defaultDispatcher: CoroutineDispatcher = Dispatchers.Default): Flow<Map<Int, ArgbColor>> = schoolList.map { sources -> sources?.let(::schoolColors).orEmpty() }.flowOn(defaultDispatcher)
