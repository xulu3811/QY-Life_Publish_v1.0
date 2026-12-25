package com.qingyuan.lslife.feature.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.LsRepository
import com.qingyuan.lslife.core.model.Post
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MyPostsState(
    val loading: Boolean = false,
    val activeFilter: String = "ALL",
    val allPosts: List<Post> = emptyList(),
    val posts: List<Post> = emptyList(),
    val message: String? = null
)

@HiltViewModel
class MyPostsViewModel @Inject constructor(
    private val repository: LsRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val initialFilter = (savedStateHandle.get<String>("status") ?: "ALL").uppercase()
    private val _state = MutableStateFlow(MyPostsState(activeFilter = initialFilter))
    val state = _state.asStateFlow()

    fun selectFilter(filter: String) {
        val next = filter.uppercase()
        _state.update { s ->
            s.copy(activeFilter = next, posts = applyFilter(s.allPosts, next))
        }
    }

    fun load() {
        _state.update { it.copy(loading = true, message = null) }
        viewModelScope.launch {
            val res = repository.posts(mine = true, pageSize = 50)
            if (res.isSuccess) {
                val all = res.getOrNull()?.list.orEmpty()
                _state.update { s ->
                    s.copy(
                        loading = false,
                        allPosts = all,
                        posts = applyFilter(all, s.activeFilter),
                    )
                }
            } else {
                _state.update { it.copy(loading = false, message = res.exceptionOrNull()?.message ?: "加载失败") }
            }
        }
    }

    fun countForFilter(filter: String): Int = applyFilter(_state.value.allPosts, filter.uppercase()).size

    private fun applyFilter(list: List<Post>, filter: String): List<Post> {
        if (filter == "ALL") return list
        return list.filter { post ->
            val ps = post.status.uppercase()
            when (filter) {
                "DRAFT" -> ps == "DRAFT"
                "PENDING" -> ps in setOf("PENDING_AUTO", "PENDING_MANUAL", "PENDING_REVIEW", "AI_REVIEWING", "MANUAL_REVIEWING")
                "PUBLISHED" -> ps == "PUBLISHED"
                "ARCHIVED" -> ps in setOf("PAUSED", "EXPIRED", "REJECTED", "TAKEN_DOWN", "REMOVED", "ARCHIVED")
                else -> true
            }
        }
    }

    fun updateStatus(id: String, status: String) {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val res = repository.updatePostStatus(id, status)
            if (res.isSuccess) {
                _state.update { it.copy(message = if (status.uppercase() == "PAUSED") "已下架/暂停展示" else "已重新上架") }
                load()
            } else {
                _state.update { it.copy(loading = false, message = res.exceptionOrNull()?.message ?: "操作失败") }
            }
        }
    }

    fun refreshPost(id: String) {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val res = repository.refreshPost(id)
            if (res.isSuccess) {
                _state.update { it.copy(message = "擦亮成功，排名已提升！") }
                load()
            } else {
                _state.update { it.copy(loading = false, message = res.exceptionOrNull()?.message ?: "擦亮失败") }
            }
        }
    }

    fun deletePost(id: String) {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val res = repository.deletePost(id)
            if (res.isSuccess) {
                _state.update { it.copy(message = "删除成功") }
                load()
            } else {
                _state.update { it.copy(loading = false, message = res.exceptionOrNull()?.message ?: "删除失败") }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}
