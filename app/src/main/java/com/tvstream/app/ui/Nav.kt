package com.tvstream.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tvstream.app.data.NavLink
import kotlinx.coroutines.CancellationException

sealed interface Screen {
    data object Home : Screen
    data class Browse(val title: String, val url: String) : Screen
    data class Genres(val genres: List<NavLink>) : Screen
    data object Search : Screen
    data class Detail(val url: String, val title: String, val poster: String?) : Screen
    /** Titre conseillé, pas encore trouvé sur le site. */
    data class Find(val title: String, val id: String, val tv: Boolean) : Screen
    data object Settings : Screen
    data object Profiles : Screen
    data object WatchList : Screen
    data object Calendar : Screen
    data object Animes : Screen
    data class EditProfile(val id: String?) : Screen
    /** Téléphone : télécommande de la TV (Caster). */
    data object Remote : Screen
    data object Discord : Screen
}

/** Entrée de pile : garde les données chargées et la clé du dernier élément focalisé. */
class Entry(val screen: Screen) {
    val id: Long = next++
    var focusKey: String? = null
    val cache = HashMap<String, Any>()

    private companion object { var next = 0L }
}

class Navigator(initial: List<Screen>) {
    val stack = mutableStateListOf<Entry>().apply { initial.forEach { add(Entry(it)) } }
    val current get() = stack.last()

    fun push(s: Screen) { stack += Entry(s) }
    fun pop(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun replace(s: Screen) { stack[stack.lastIndex] = Entry(s) }
    fun resetTo(s: Screen) { stack.clear(); stack += Entry(s) }
}

val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator absent") }

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Error(val message: String) : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
}

/** Charge des données une seule fois par entrée de pile (retour instantané, focus restauré). */
@Suppress("UNCHECKED_CAST")
@Composable
fun <T : Any> rememberLoad(entry: Entry, key: String, loader: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var reload by remember { mutableIntStateOf(0) }
    var state by remember(key, reload) {
        mutableStateOf<Load<T>>((entry.cache[key] as? T)?.let { Load.Ok(it) } ?: Load.Loading)
    }
    LaunchedEffect(key, reload) {
        if (state !is Load.Ok) {
            state = try {
                Load.Ok(loader().also { entry.cache[key] = it })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Error(e.message ?: e.toString())
            }
        }
    }
    return state to {
        entry.cache.remove(key)
        com.tvstream.app.data.Repository.clearCache()
        reload++
    }
}
