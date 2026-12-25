package com.qingyuan.lslife.feature.publish

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.AddressManager
import com.qingyuan.lslife.core.data.AddressNode
import com.qingyuan.lslife.core.data.AuthRepository
import com.qingyuan.lslife.core.data.CategoryRepository
import com.qingyuan.lslife.core.data.LsRepository
import com.qingyuan.lslife.core.model.AttributeSchema
import com.qingyuan.lslife.core.model.CategoryNode
import com.qingyuan.lslife.core.model.Post
import com.qingyuan.lslife.core.model.Quota
import com.qingyuan.lslife.core.model.TradeMode
import com.qingyuan.lslife.core.network.CreatePostRequest
import com.qingyuan.lslife.core.network.PresetCoverItem
import com.qingyuan.lslife.core.network.PublishTemplateItem
import com.qingyuan.lslife.core.network.RealtimeClient
import com.qingyuan.lslife.core.network.SmartCopyVariant
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import javax.inject.Inject

@Serializable
private data class LocalDraftSnapshot(
    val categoryId: String = "",
    val selectedCategoryPath: String = "",
    val intent: String = "SUPPLY",
    val title: String = "",
    val description: String = "",
    val priceType: String = "EXACT",
    val price: String = "",
    val priceMin: String = "",
    val priceMax: String = "",
    val priceUnit: String = "元",
    val contactPhone: String = "",
    val contactWechat: String = "",
    val images: List<String> = emptyList(),
    val locationRegion: String = "",
    val locationDetail: String = "",
    val attributesJson: String = "{}",
    val updatedAt: Long = 0L,
)

data class PublishUiState(
    val publisherType: String = "INDIVIDUAL",
    val merchantId: String? = null,
    val listingType: String = "GOODS",

    // 分类树与动态 Schema
    val categoryTree: List<CategoryNode> = emptyList(),
    val loadingCategories: Boolean = false,
    val categoryError: String? = null,
    val selectedCategory: CategoryNode? = null,
    val selectedCategoryPath: String = "请选择分类",
    val categoryId: String = "second_hand",
    val requireCategorySelection: Boolean = false,
    val preSelectedLevel1Id: String? = null,

    // 发布目标（供/需）与场景模版 / 3D 预设图库
    val intent: String = "SUPPLY", // SUPPLY | DEMAND
    val presets: List<PresetCoverItem> = OFFLINE_PRESET_COVERS,
    val categoryPresets: List<PresetCoverItem> = emptyList(),
    val templates: List<PublishTemplateItem> = emptyList(),

    // 动态属性表单
    val categorySchemas: List<AttributeSchema> = emptyList(),
    val attributesMap: Map<String, Any> = emptyMap(),

    // 核心内容
    val title: String = "",
    val description: String = "",
    val priceType: String = "EXACT", // EXACT | RANGE | NEGOTIABLE | FREE
    val price: String = "",
    val priceMin: String = "",
    val priceMax: String = "",
    val priceUnit: String = "元",
    val contactPhone: String = "",
    val contactWechat: String = "",
    val tradeMode: TradeMode = TradeMode.INFO_PUBLISH,
    val images: List<String> = emptyList(),
    val locationRegion: String = "",
    val locationDetail: String = "",
    val currentUserNickname: String = "清远用户",
    val currentUserAvatar: String? = null,

    // 智能文案 3 风格候选
    val aiOptimizing: Boolean = false,
    val smartVariants: List<SmartCopyVariant> = emptyList(),
    val showSmartVariantsSheet: Boolean = false,

    // 草稿箱（本地自动暂存 + 云端草稿列表）
    val drafts: List<Post> = emptyList(),
    val loadingDrafts: Boolean = false,
    val savingDraft: Boolean = false,
    val hasRecoverableLocalDraft: Boolean = false,
    val isEditingDraft: Boolean = false,
    val isDirty: Boolean = false,

    // 状态与配额
    val quota: Quota? = null,
    val submitting: Boolean = false,
    val message: String? = null,
    val success: Boolean = false,
    val editingPostId: String? = null,
    val publishedPostId: String? = null,
    val addressNodes: List<AddressNode> = emptyList(),
    val useUrgentTag: Boolean = false,
    val isKycVerified: Boolean = false,
    /** 与清远运营台实时同步：true=禁止未实名用户发布「商品/服务」；false=允许未实名用户发布并提交至审批中心 */
    val requireRealNameForServicePublish: Boolean = true,
    val publishPolicyLoaded: Boolean = false,
)

@HiltViewModel
class PublishViewModel @Inject constructor(
    private val repo: LsRepository,
    private val addressManager: AddressManager,
    private val categoryRepo: CategoryRepository,
    private val authRepo: AuthRepository,
    private val realtimeClient: RealtimeClient,
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val draftPrefs by lazy { context.getSharedPreferences("publish_local_draft", Context.MODE_PRIVATE) }
    private val userPrefs by lazy { context.getSharedPreferences("publish_user_prefs", Context.MODE_PRIVATE) }

    private val isEditMode = savedStateHandle.get<String>("postId")?.let { it.isNotBlank() && it != "{postId}" } == true
    private val initialCategoryId = savedStateHandle.get<String>("categoryId")?.takeIf { it.isNotBlank() && it != "{categoryId}" } ?: "second_hand"

    private val _state = MutableStateFlow(PublishUiState(categoryId = initialCategoryId))
    val state: StateFlow<PublishUiState> = _state

    private var currentUserId: String = ""
    private var autoSaveJob: Job? = null

    init {
        loadCategories()
        loadAddresses()
        observeUserState()
        loadPublishPolicy()
        observePublishPolicyUpdates()
        loadDrafts()
        if (!isEditMode) {
            prefillRememberedFields()
        }
    }

    fun loadPublishPolicy() {
        viewModelScope.launch {
            repo.getPublishPolicy().onSuccess { policy ->
                _state.update {
                    it.copy(
                        requireRealNameForServicePublish = policy.requireRealNameForServicePublish,
                        publishPolicyLoaded = true,
                    )
                }
            }.onFailure {
                _state.update { it.copy(publishPolicyLoaded = true) }
            }
        }
    }

    private fun observePublishPolicyUpdates() {
        viewModelScope.launch(Dispatchers.IO) {
            realtimeClient.events.collect { text ->
                runCatching {
                    val obj = json.parseToJsonElement(text).jsonObject
                    val eventType = obj["event"]?.jsonPrimitive?.content ?: obj["type"]?.jsonPrimitive?.content
                    if (eventType == "PUBLISH_POLICY_UPDATED") {
                        val requireRealName = obj["data"]
                            ?.jsonObject
                            ?.get("requireRealNameForServicePublish")
                            ?.jsonPrimitive
                            ?.booleanOrNull
                        if (requireRealName != null) {
                            _state.update {
                                it.copy(
                                    requireRealNameForServicePublish = requireRealName,
                                    publishPolicyLoaded = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun draftKey(): String = "draft_${currentUserId.ifBlank { "guest" }}"

    private fun prefillRememberedFields() {
        val lastLocation = userPrefs.getString("last_location_region", "").orEmpty()
        val lastWechat = userPrefs.getString("last_contact_wechat", "").orEmpty()
        _state.update { s ->
            s.copy(
                locationRegion = s.locationRegion.ifBlank { lastLocation },
                contactWechat = s.contactWechat.ifBlank { lastWechat },
            )
        }
    }

    private fun observeUserState() {
        viewModelScope.launch {
            authRepo.currentUser.collect { user ->
                val newUserId = user?.id.orEmpty()
                val userChanged = newUserId != currentUserId
                currentUserId = newUserId
                _state.update { s ->
                    s.copy(
                        isKycVerified = user?.realNameStatus == "verified" || user?.isMerchant == true,
                        contactPhone = s.contactPhone.ifBlank { user?.phone.orEmpty() },
                        currentUserNickname = user?.nickname?.takeIf { it.isNotBlank() } ?: "清远用户",
                        currentUserAvatar = user?.avatar,
                    )
                }
                if (!isEditMode && userChanged) {
                    checkRecoverableLocalDraft()
                }
            }
        }
    }

    private fun checkRecoverableLocalDraft() {
        val raw = draftPrefs.getString(draftKey(), null) ?: return
        val snap = runCatching { json.decodeFromString<LocalDraftSnapshot>(raw) }.getOrNull() ?: return
        if (snap.categoryId.startsWith("cat_8_job")) {
            clearLocalDraftSnapshot()
            return
        }
        val hasContent = snap.title.isNotBlank() || snap.description.isNotBlank() || snap.images.isNotEmpty()
        if (hasContent && !_state.value.isDirty) {
            _state.update { it.copy(hasRecoverableLocalDraft = true) }
        }
    }

    private fun scheduleAutoSave() {
        val s = _state.value
        if (s.success || (s.editingPostId != null && !s.isEditingDraft)) return
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(800)
            persistLocalDraftSnapshot()
        }
    }

    private fun persistLocalDraftSnapshot() {
        val s = _state.value
        if (s.title.isBlank() && s.description.isBlank() && s.images.isEmpty() && s.attributesMap.isEmpty()) return
        val snap = LocalDraftSnapshot(
            categoryId = s.categoryId,
            selectedCategoryPath = s.selectedCategoryPath,
            intent = s.intent,
            title = s.title,
            description = s.description,
            priceType = s.priceType,
            price = s.price,
            priceMin = s.priceMin,
            priceMax = s.priceMax,
            priceUnit = s.priceUnit,
            contactPhone = s.contactPhone,
            contactWechat = s.contactWechat,
            images = s.images,
            locationRegion = s.locationRegion,
            locationDetail = s.locationDetail,
            attributesJson = buildAttributesJson(s.attributesMap, includeIntent = false).toString(),
            updatedAt = System.currentTimeMillis(),
        )
        runCatching {
            draftPrefs.edit().putString(draftKey(), json.encodeToString(snap)).apply()
        }
    }

    private fun clearLocalDraftSnapshot() {
        autoSaveJob?.cancel()
        draftPrefs.edit().remove(draftKey()).apply()
        _state.update { it.copy(hasRecoverableLocalDraft = false) }
    }

    fun restoreLocalDraft() {
        val raw = draftPrefs.getString(draftKey(), null) ?: run {
            _state.update { it.copy(hasRecoverableLocalDraft = false) }
            return
        }
        val snap = runCatching { json.decodeFromString<LocalDraftSnapshot>(raw) }.getOrNull() ?: run {
            clearLocalDraftSnapshot()
            return
        }
        if (snap.categoryId.startsWith("cat_8_job")) {
            clearLocalDraftSnapshot()
            return
        }
        val restoredAttrs = parseJsonObjectToMap(
            runCatching { json.decodeFromString<JsonObject>(snap.attributesJson) }.getOrNull() ?: JsonObject(emptyMap())
        )
        _state.update { s ->
            s.copy(
                categoryId = snap.categoryId.ifBlank { s.categoryId },
                intent = snap.intent.ifBlank { "SUPPLY" },
                title = snap.title,
                description = snap.description,
                priceType = snap.priceType.ifBlank { "EXACT" },
                price = snap.price,
                priceMin = snap.priceMin,
                priceMax = snap.priceMax,
                priceUnit = snap.priceUnit.ifBlank { "元" },
                contactPhone = snap.contactPhone.ifBlank { s.contactPhone },
                contactWechat = snap.contactWechat,
                images = snap.images,
                locationRegion = snap.locationRegion.ifBlank { s.locationRegion },
                locationDetail = snap.locationDetail,
                attributesMap = restoredAttrs,
                hasRecoverableLocalDraft = false,
                requireCategorySelection = false,
                isDirty = true,
                message = "已恢复上次未完成的草稿",
            )
        }
        val tree = _state.value.categoryTree
        if (tree.isNotEmpty() && snap.categoryId.isNotBlank()) {
            val found = findExactNodeAndPath(tree, snap.categoryId)
            if (found != null && found.first.isLeaf) {
                onSelectLeafCategory(found.first, found.second, retainAttributes = true)
            }
        }
    }

    fun dismissLocalDraft() {
        clearLocalDraftSnapshot()
    }

    fun hasUnsavedChanges(): Boolean {
        val s = _state.value
        if (s.success || !s.isDirty) return false
        return s.title.isNotBlank() || s.description.isNotBlank() || s.images.isNotEmpty() || s.attributesMap.isNotEmpty()
    }

    fun discardAndClearLocalDraft() {
        clearLocalDraftSnapshot()
        _state.update { it.copy(isDirty = false) }
    }

    private fun loadAddresses() {
        viewModelScope.launch {
            val nodes = addressManager.getAddresses()
            _state.update { it.copy(addressNodes = nodes) }
        }
    }

    private fun loadCategories() {
        viewModelScope.launch {
            categoryRepo.getCategoryTree()
        }
        viewModelScope.launch {
            categoryRepo.categoryTree.collect { tree ->
                _state.update { it.copy(categoryTree = tree) }
                if (tree.isNotEmpty() && _state.value.selectedCategory == null) {
                    val initialId = _state.value.categoryId
                    val targetNodeAndPath = findExactNodeAndPath(tree, initialId)
                    if (targetNodeAndPath != null && targetNodeAndPath.first.isLeaf) {
                        onSelectLeafCategory(targetNodeAndPath.first, targetNodeAndPath.second, retainAttributes = true)
                    } else if (!isEditMode && !_state.value.hasRecoverableLocalDraft) {
                        _state.update {
                            it.copy(
                                requireCategorySelection = true,
                                preSelectedLevel1Id = targetNodeAndPath?.first?.id,
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            categoryRepo.loading.collect { loading ->
                _state.update { it.copy(loadingCategories = loading) }
            }
        }
        viewModelScope.launch {
            categoryRepo.error.collect { err ->
                _state.update { it.copy(categoryError = err) }
            }
        }
    }

    fun retryLoadCategories() {
        viewModelScope.launch {
            categoryRepo.getCategoryTree(forceRefresh = true)
        }
    }

    fun onCategorySelectionShown() = _state.update { it.copy(requireCategorySelection = false) }

    private fun findExactNodeAndPath(
        nodes: List<CategoryNode>,
        targetId: String,
        pathPrefix: String = "",
    ): Pair<CategoryNode, String>? {
        for (node in nodes) {
            val currentPath = if (pathPrefix.isEmpty()) node.name else "$pathPrefix > ${node.name}"
            if (node.id == targetId) return node to currentPath
            if (node.children.isNotEmpty()) {
                val found = findExactNodeAndPath(node.children, targetId, currentPath)
                if (found != null) return found
            }
        }
        return null
    }

    fun loadQuota() {
        viewModelScope.launch {
            repo.quota().onSuccess { q -> _state.update { it.copy(quota = q) } }
        }
    }

    fun loadDrafts() {
        viewModelScope.launch {
            _state.update { it.copy(loadingDrafts = true) }
            repo.getPostDrafts().onSuccess { page ->
                _state.update { it.copy(drafts = page.list, loadingDrafts = false) }
            }.onFailure {
                _state.update { it.copy(loadingDrafts = false) }
            }
        }
    }

    private fun loadPresetsForCategory(categoryId: String) {
        val prefix = resolveCategoryPrefix(categoryId)
        val offlineCatPresets = OFFLINE_PRESET_COVERS.filter { it.categoryPrefix == prefix }
        val offlineTemplates = OFFLINE_PUBLISH_TEMPLATES.filter { it.categoryPrefix == prefix }
        _state.update {
            it.copy(
                presets = if (offlineCatPresets.isNotEmpty()) offlineCatPresets + OFFLINE_PRESET_COVERS.filter { p -> p.categoryPrefix != prefix } else OFFLINE_PRESET_COVERS,
                categoryPresets = offlineCatPresets.ifEmpty { OFFLINE_PRESET_COVERS.take(4) },
                templates = offlineTemplates,
            )
        }
        viewModelScope.launch {
            repo.getPublishPresets(categoryId).onSuccess { res ->
                if (res.presets.isNotEmpty()) {
                    _state.update { s ->
                        s.copy(
                            presets = res.presets,
                            categoryPresets = res.categoryPresets.ifEmpty {
                                res.presets.filter { it.categoryPrefix == prefix }.ifEmpty { res.presets.take(4) }
                            },
                            templates = res.templates.ifEmpty { s.templates },
                        )
                    }
                }
            }
        }
    }

    fun onSelectLeafCategory(leafNode: CategoryNode, fullPath: String, retainAttributes: Boolean = false) {
        val mode = leafNode.tradeMode
        val serverSchemas = if (leafNode.attributeSchema.isNotEmpty()) {
            CategorySchemaRegistry.fromDynamicFields(leafNode.attributeSchema)
        } else {
            emptyList()
        }
        val schemas = serverSchemas.ifEmpty {
            CategorySchemaRegistry.getCategorySchema(leafNode.id, leafNode.name)
        }
        val meta = getCategoryMeta(leafNode.id)
        val inferredIntent = when (leafNode.id) {
            "cat_7_carpool_person2car" -> "DEMAND"
            else -> if (retainAttributes) _state.value.intent else "SUPPLY"
        }
        _state.update {
            it.copy(
                selectedCategory = leafNode,
                selectedCategoryPath = fullPath,
                categoryId = leafNode.id,
                tradeMode = mode,
                categorySchemas = schemas,
                intent = inferredIntent,
                priceUnit = if (retainAttributes && it.priceUnit.isNotBlank()) it.priceUnit else meta.defaultPriceUnit,
                attributesMap = if (retainAttributes) it.attributesMap else emptyMap(),
            )
        }
        loadPresetsForCategory(leafNode.id)
    }

    fun onIntent(newIntent: String) {
        _state.update { it.copy(intent = newIntent, isDirty = true) }
        scheduleAutoSave()
    }

    fun onAttributeChange(key: String, value: Any) {
        _state.update { s ->
            val updated = s.attributesMap.toMutableMap()
            if (value is String && value.isBlank()) {
                updated.remove(key)
            } else if (value is Collection<*> && value.isEmpty()) {
                updated.remove(key)
            } else {
                updated[key] = value
            }
            s.copy(attributesMap = updated, isDirty = true)
        }
        scheduleAutoSave()
    }

    fun applyTemplate(tpl: PublishTemplateItem) {
        val parsedAttrs = parseJsonObjectToMap(tpl.recommendedAttributes)
        val recommendedPreset = _state.value.presets.find { it.id == tpl.recommendedPresetId }
            ?: OFFLINE_PRESET_COVERS.find { it.id == tpl.recommendedPresetId }

        _state.update { s ->
            val merged = s.attributesMap.toMutableMap().apply { putAll(parsedAttrs) }
            val nextImages = if (s.images.isEmpty() && recommendedPreset != null) {
                listOf(recommendedPreset.url)
            } else {
                s.images
            }
            s.copy(
                intent = tpl.intent.ifBlank { s.intent },
                title = tpl.titlePattern.take(30),
                description = tpl.descriptionTemplate,
                priceType = tpl.defaultPriceType.ifBlank { s.priceType },
                priceUnit = tpl.defaultPriceUnit.ifBlank { s.priceUnit },
                attributesMap = merged,
                images = nextImages,
                isDirty = true,
                message = "已套用「${tpl.label}」模版，可直接微调发布",
            )
        }
        scheduleAutoSave()
    }

    fun addPresetCover(preset: PresetCoverItem) {
        _state.update { s ->
            if (s.images.contains(preset.url)) {
                return@update s.copy(message = "该 3D 示意图已在封面列表中")
            }
            if (s.images.size >= 9) {
                return@update s.copy(message = "最多添加 9 张图片")
            }
            s.copy(
                images = s.images + preset.url,
                isDirty = true,
                message = "已添加 3D 预设封面「${preset.title}」",
            )
        }
        scheduleAutoSave()
    }

    fun assembleSmartTitle() {
        val s = _state.value
        val smart = buildSmartTitle(
            categoryId = s.categoryId,
            categoryName = s.selectedCategory?.name,
            intent = s.intent,
            attributes = s.attributesMap,
            locationRegion = s.locationRegion,
            price = s.price,
            priceType = s.priceType,
            priceUnit = s.priceUnit,
        )
        _state.update { it.copy(title = smart, isDirty = true, message = "已智能拼装标题") }
        scheduleAutoSave()
    }

    fun loadPost(id: String) {
        if (id == "{postId}" || id.isBlank()) return
        viewModelScope.launch {
            repo.post(id).onSuccess { post ->
                applyPostToEditor(post)
            }
        }
    }

    fun loadDraftIntoEditor(post: Post) {
        applyPostToEditor(post)
        _state.update { it.copy(message = "已载入草稿，可继续编辑或发布") }
    }

    private fun applyPostToEditor(post: Post) {
        val attrs = parseJsonObjectToMap(post.attributes).toMutableMap()
        val restoredIntent = (attrs.remove("intent") as? String)?.takeIf { it == "SUPPLY" || it == "DEMAND" } ?: "SUPPLY"
        val priceMinStr = post.priceMinCents?.let { formatYuanFromCents(it) } ?: ""
        val priceMaxStr = post.priceMaxCents?.let { formatYuanFromCents(it) } ?: ""
        val exactPriceStr = post.price?.let { formatCleanDouble(it) }
            ?: post.priceCents?.let { formatYuanFromCents(it) }
            ?: ""
        val resolvedCatId = post.categoryId?.takeIf { it.isNotBlank() } ?: post.category
        val isDraftPost = post.status.uppercase() == "DRAFT"

        _state.update { s ->
            s.copy(
                editingPostId = post.id,
                isEditingDraft = isDraftPost,
                publisherType = post.publisherType,
                merchantId = post.merchantId,
                listingType = post.listingType,
                categoryId = resolvedCatId,
                intent = restoredIntent,
                title = if (isDraftPost && post.title == "未命名草稿") "" else post.title,
                description = post.description,
                priceType = post.priceType.ifBlank { "EXACT" },
                price = exactPriceStr,
                priceMin = priceMinStr,
                priceMax = priceMaxStr,
                priceUnit = post.priceUnit?.takeIf { it.isNotBlank() } ?: getCategoryMeta(resolvedCatId).defaultPriceUnit,
                contactPhone = post.contactPhone?.takeIf { it.isNotBlank() } ?: s.contactPhone,
                contactWechat = post.contactWechat.orEmpty(),
                tradeMode = post.tradeMode,
                images = post.images,
                locationRegion = listOfNotNull(
                    post.province?.takeIf { it.isNotBlank() },
                    post.city?.takeIf { it.isNotBlank() },
                    post.district?.takeIf { it.isNotBlank() },
                    post.town?.takeIf { it.isNotBlank() },
                ).joinToString("-"),
                locationDetail = post.streetAddress ?: "",
                attributesMap = attrs,
                requireCategorySelection = false,
                hasRecoverableLocalDraft = false,
                isDirty = false,
            )
        }
        val tree = _state.value.categoryTree
        if (tree.isNotEmpty()) {
            val found = findExactNodeAndPath(tree, resolvedCatId)
                ?: categoryRepo.findLeafCategoryAndPath(tree, resolvedCatId)
                ?: categoryRepo.findFirstLeafAndPath(tree)
            if (found != null) {
                onSelectLeafCategory(found.first, found.second, retainAttributes = true)
            }
        }
    }

    fun deleteDraft(id: String) {
        viewModelScope.launch {
            repo.deletePost(id).onSuccess {
                _state.update { s ->
                    s.copy(
                        drafts = s.drafts.filterNot { it.id == id },
                        editingPostId = if (s.editingPostId == id) null else s.editingPostId,
                        isEditingDraft = if (s.editingPostId == id) false else s.isEditingDraft,
                        message = "草稿已删除",
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(message = "删除草稿失败: ${e.message}") }
            }
        }
    }

    fun onTitle(v: String) {
        _state.update { it.copy(title = v.take(30), isDirty = true) }
        scheduleAutoSave()
    }

    fun onDescription(v: String) {
        _state.update { it.copy(description = v, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPriceType(type: String) {
        _state.update { it.copy(priceType = type, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPrice(v: String) {
        _state.update { it.copy(price = v.filter { c -> c.isDigit() || c == '.' }, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPriceMin(v: String) {
        _state.update { it.copy(priceMin = v.filter { c -> c.isDigit() || c == '.' }, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPriceMax(v: String) {
        _state.update { it.copy(priceMax = v.filter { c -> c.isDigit() || c == '.' }, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPriceUnit(v: String) {
        _state.update { it.copy(priceUnit = v.take(12), isDirty = true) }
        scheduleAutoSave()
    }

    fun onContactPhone(v: String) {
        _state.update { it.copy(contactPhone = v.filter { c -> c.isDigit() }.take(15), isDirty = true) }
        scheduleAutoSave()
    }

    fun onContactWechat(v: String) {
        val cleaned = v.trim().take(40)
        _state.update { it.copy(contactWechat = cleaned, isDirty = true) }
        userPrefs.edit().putString("last_contact_wechat", cleaned).apply()
        scheduleAutoSave()
    }

    fun onImagesSelected(uris: List<String>) {
        _state.update { s ->
            s.copy(images = (s.images + uris).distinct().take(9), isDirty = true)
        }
        scheduleAutoSave()
    }

    fun removeImage(uri: String) {
        _state.update { it.copy(images = it.images - uri, isDirty = true) }
        scheduleAutoSave()
    }

    fun onLocationRegion(l: String) {
        _state.update { it.copy(locationRegion = l, isDirty = true) }
        if (l.isNotBlank()) {
            userPrefs.edit().putString("last_location_region", l).apply()
        }
        scheduleAutoSave()
    }

    fun onLocationRegionAutoFilled(region: String) {
        if (region.isBlank()) return
        _state.update { s ->
            if (s.locationRegion.isBlank()) s.copy(locationRegion = region) else s
        }
    }

    fun onLocationDetail(l: String) {
        _state.update { it.copy(locationDetail = l, isDirty = true) }
        scheduleAutoSave()
    }

    fun onPublisherType(type: String, merchantId: String? = null) = _state.update {
        it.copy(publisherType = type, merchantId = merchantId)
    }

    fun onListingType(type: String) = _state.update { it.copy(listingType = type) }

    fun generateAiDescription() {
        val s = _state.value
        val hint = if (s.title.isNotBlank()) s.title else s.selectedCategoryPath
        val priceText = when (s.priceType) {
            "RANGE" -> listOf(s.priceMin, s.priceMax).filter { it.isNotBlank() }.joinToString("-")
            "EXACT" -> s.price
            else -> ""
        }
        _state.update { it.copy(aiOptimizing = true) }
        viewModelScope.launch {
            repo.aiGenerateDescription(
                title = hint,
                categoryId = s.categoryId,
                draft = s.description,
                intent = s.intent,
                price = priceText.takeIf { it.isNotBlank() },
                priceType = s.priceType,
                priceUnit = s.priceUnit,
                location = s.locationRegion.ifBlank { "清远本地" },
                attributes = buildAttributesJson(s.attributesMap, includeIntent = false),
            ).onSuccess { res ->
                val list = res.variants.ifEmpty {
                    listOf(
                        SmartCopyVariant(
                            style = "标准专业版",
                            title = res.title.ifBlank { s.title },
                            description = res.description.ifBlank { s.description },
                        )
                    )
                }
                _state.update {
                    it.copy(
                        aiOptimizing = false,
                        smartVariants = list,
                        showSmartVariantsSheet = true,
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        aiOptimizing = false,
                        message = "智能文案生成失败: ${e.message}",
                    )
                }
            }
        }
    }

    fun applySmartVariant(variant: SmartCopyVariant) {
        _state.update { s ->
            s.copy(
                title = variant.title.ifBlank { s.title }.take(30),
                description = variant.description.ifBlank { s.description },
                showSmartVariantsSheet = false,
                isDirty = true,
                message = "已应用「${variant.style}」文案",
            )
        }
        scheduleAutoSave()
    }

    fun dismissSmartVariants() = _state.update { it.copy(showSmartVariantsSheet = false) }
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun setMessage(msg: String) = _state.update { it.copy(message = msg) }
    fun setUseUrgentTag(use: Boolean) = _state.update { it.copy(useUrgentTag = use) }

    /** 保存到云端草稿箱（不消耗发帖额度、无需实名拦截，可多端恢复） */
    fun saveDraft(onSaved: (() -> Unit)? = null) {
        val s = _state.value
        if (s.savingDraft || s.submitting) return
        if (s.title.isBlank() && s.description.isBlank() && s.images.isEmpty()) {
            _state.update { it.copy(message = "请先填写标题、描述或添加图片后再保存草稿") }
            return
        }
        _state.update { it.copy(savingDraft = true) }
        viewModelScope.launch {
            val uploadRes = runCatching { uploadImagesPreservingOrder(s.images) }
            if (uploadRes.isFailure) {
                _state.update { it.copy(savingDraft = false, message = "草稿图片上传失败: ${uploadRes.exceptionOrNull()?.message}") }
                return@launch
            }
            val (uploadedUrls, md5Hashes) = uploadRes.getOrThrow()
            val req = buildCreatePostRequest(s, uploadedUrls, md5Hashes, isDraft = true)
            val result = if (s.editingPostId != null) {
                repo.updatePost(s.editingPostId, req)
            } else {
                repo.createPost(req)
            }
            result.onSuccess { savedPost ->
                clearLocalDraftSnapshot()
                _state.update {
                    it.copy(
                        savingDraft = false,
                        editingPostId = savedPost.id,
                        isEditingDraft = true,
                        isDirty = false,
                        images = uploadedUrls,
                        message = "已保存至云端草稿箱",
                    )
                }
                loadDrafts()
                onSaved?.invoke()
            }.onFailure { e ->
                _state.update { it.copy(savingDraft = false, message = "保存草稿失败: ${e.message}") }
            }
        }
    }

    fun submit() {
        val s = _state.value
        if (s.submitting || s.savingDraft) return
        if (s.selectedCategory == null || !s.selectedCategory.isLeaf) {
            _state.update { it.copy(message = "请选择具体的最底层叶子类目后发布") }
            return
        }
        if (s.title.trim().length < 2) {
            _state.update { it.copy(message = "标题请至少填写 2 个字") }
            return
        }
        if (s.description.trim().length < 2) {
            _state.update { it.copy(message = "详情描述请至少填写 2 个字") }
            return
        }
        if (resolveCategoryPrefix(s.categoryId) == "cat_1_idle" && s.images.isEmpty()) {
            _state.update { it.copy(message = "个人闲置类信息请至少上传 1 张实拍图或选择 1 张 3D 预设示意图") }
            return
        }
        // 客户端提前校验动态属性必填项，避免图片上传后才被服务端驳回
        for (schema in s.categorySchemas) {
            if (!schema.isRequired) continue
            val value = s.attributesMap[schema.key]
            val empty = value == null ||
                (value is String && value.isBlank()) ||
                (value is Collection<*> && value.isEmpty())
            if (empty) {
                _state.update { it.copy(message = "请完善必填属性：${schema.label}") }
                return
            }
        }
        if (s.priceType == "RANGE") {
            val minV = s.priceMin.toDoubleOrNull()
            val maxV = s.priceMax.toDoubleOrNull()
            if (minV == null || maxV == null || minV > maxV) {
                _state.update { it.copy(message = "请填写正确的区间价格范围") }
                return
            }
        }
        if (s.contactPhone.isBlank()) {
            _state.update { it.copy(message = "发布必须填写联系电话") }
            return
        }
        if (s.publisherType == "INDIVIDUAL" && !s.isKycVerified && s.requireRealNameForServicePublish) {
            _state.update { it.copy(message = "平台已开启实名发布管控：未实名认证用户暂不可发布「商品/服务」，请先完成实名认证（可先存草稿）") }
            return
        }

        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val uploadRes = runCatching { uploadImagesPreservingOrder(s.images) }
            if (uploadRes.isFailure) {
                _state.update { it.copy(submitting = false, message = "图片上传失败: ${uploadRes.exceptionOrNull()?.message}") }
                return@launch
            }
            val (uploadedUrls, md5Hashes) = uploadRes.getOrThrow()
            val req = buildCreatePostRequest(s, uploadedUrls, md5Hashes, isDraft = false)

            val result = if (s.editingPostId != null) {
                repo.updatePost(s.editingPostId, req)
            } else {
                repo.createPost(req)
            }

            result.onSuccess { post ->
                clearLocalDraftSnapshot()
                if (s.locationRegion.isNotBlank()) {
                    userPrefs.edit().putString("last_location_region", s.locationRegion).apply()
                }
                val successMsg = when {
                    post.status.uppercase() == "PENDING_MANUAL" -> "已提交至审批中心，正在等待管理员审核"
                    s.editingPostId != null && !s.isEditingDraft -> "修改成功"
                    else -> "发布成功"
                }
                _state.update {
                    it.copy(
                        message = successMsg,
                        success = true,
                        isDirty = false,
                        publishedPostId = post.id,
                        submitting = false,
                    )
                }
                loadQuota()
                loadDrafts()
            }.onFailure { e ->
                _state.update { it.copy(submitting = false, message = e.message ?: "发布失败") }
            }
        }
    }

    /** 仅上传本地新增图片，保留原有顺序；已托管 URL（http / /assets/ / /uploads/）直接复用 */
    private suspend fun uploadImagesPreservingOrder(images: List<String>): Pair<List<String>, List<String>> {
        if (images.isEmpty()) return emptyList<String>() to emptyList()
        val resultUrls = MutableList(images.size) { "" }
        val localIndices = mutableListOf<Int>()
        val md5Hashes = mutableListOf<String>()
        val compressedParts = mutableListOf<Pair<Int, okhttp3.MultipartBody.Part>>()

        coroutineScope {
            images.mapIndexed { index, uri ->
                async(Dispatchers.IO) {
                    if (isHostedImageUrl(uri)) {
                        synchronized(resultUrls) { resultUrls[index] = uri }
                    } else {
                        val bytes = ImageCompressor.compress(context, uri)
                        val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
                        val reqFile = bytes.toRequestBody("image/*".toMediaTypeOrNull())
                        val part = okhttp3.MultipartBody.Part.createFormData("images", "upload_${index}.jpg", reqFile)
                        synchronized(compressedParts) {
                            md5Hashes.add(md5)
                            compressedParts.add(index to part)
                        }
                    }
                }
            }.awaitAll()
        }

        val sortedLocal = compressedParts.sortedBy { it.first }
        if (sortedLocal.isNotEmpty()) {
            sortedLocal.forEach { localIndices.add(it.first) }
            val res = repo.uploadImagesBatch(sortedLocal.map { it.second })
            if (res.isSuccess) {
                val batchUrls = res.getOrNull()?.urls ?: throw Exception("批量上传返回空地址")
                if (batchUrls.size != localIndices.size) {
                    throw Exception("批量上传图片数量不匹配")
                }
                localIndices.forEachIndexed { idx, originalSlot ->
                    resultUrls[originalSlot] = batchUrls[idx]
                }
            } else {
                throw Exception(res.exceptionOrNull()?.message ?: "批量图片上传失败")
            }
        }

        return resultUrls.filter { it.isNotBlank() } to md5Hashes
    }

    private fun isHostedImageUrl(uri: String): Boolean {
        return uri.startsWith("http://") ||
            uri.startsWith("https://") ||
            uri.startsWith("/assets/") ||
            uri.startsWith("/uploads/")
    }

    private fun buildCreatePostRequest(
        s: PublishUiState,
        uploadedUrls: List<String>,
        md5Hashes: List<String>,
        isDraft: Boolean,
    ): CreatePostRequest {
        val mergedAttributes = buildAttributesJson(s.attributesMap, includeIntent = true, intent = s.intent)
        val addressParts = s.locationRegion.split("-").map { it.trim() }.filter { it.isNotBlank() }

        val resolvedPrice: Double? = when (s.priceType) {
            "EXACT" -> s.price.toDoubleOrNull()
            "FREE" -> 0.0
            else -> null
        }
        val minCents = if (s.priceType == "RANGE") s.priceMin.toDoubleOrNull()?.let { Math.round(it * 100).toInt() } else null
        val maxCents = if (s.priceType == "RANGE") s.priceMax.toDoubleOrNull()?.let { Math.round(it * 100).toInt() } else null

        return CreatePostRequest(
            category = s.categoryId.ifBlank { "cat_1_idle_other" },
            categoryId = s.selectedCategory?.id ?: s.categoryId.takeIf { it.isNotBlank() },
            title = s.title.trim().ifBlank { if (isDraft) "未命名草稿" else "清远同城信息" },
            description = s.description.trim(),
            priceType = s.priceType,
            price = resolvedPrice,
            priceMinCents = minCents,
            priceMaxCents = maxCents,
            priceUnit = s.priceUnit.takeIf { it.isNotBlank() },
            useUrgentTag = s.useUrgentTag,
            isDraft = isDraft,
            contactPhone = s.contactPhone.takeIf { it.isNotBlank() },
            contactWechat = s.contactWechat.takeIf { it.isNotBlank() },
            tradeMode = s.tradeMode.name,
            images = uploadedUrls,
            imageHashes = md5Hashes,
            publisherType = s.publisherType,
            merchantId = s.merchantId,
            listingType = s.listingType,
            attributes = mergedAttributes,
            province = addressParts.getOrNull(0),
            city = addressParts.getOrNull(1),
            district = addressParts.getOrNull(2),
            town = addressParts.getOrNull(3),
            streetAddress = s.locationDetail.takeIf { it.isNotBlank() },
        )
    }

    private fun buildAttributesJson(
        attrs: Map<String, Any>,
        includeIntent: Boolean,
        intent: String = _state.value.intent,
    ): JsonObject = buildJsonObject {
        if (includeIntent) {
            put("intent", JsonPrimitive(intent))
        }
        attrs.forEach { (k, v) ->
            when (v) {
                is String -> put(k, JsonPrimitive(v))
                is Number -> put(k, JsonPrimitive(v))
                is Boolean -> put(k, JsonPrimitive(v))
                is Collection<*> -> {
                    val arr = buildJsonArray {
                        v.forEach { item ->
                            if (item != null) add(JsonPrimitive(item.toString()))
                        }
                    }
                    put(k, arr)
                }
                else -> put(k, JsonPrimitive(v.toString()))
            }
        }
    }

    private fun parseJsonObjectToMap(obj: JsonObject): Map<String, Any> {
        return obj.mapValues { (_, element) ->
            when (element) {
                is JsonPrimitive -> element.content
                is JsonArray -> element.map { if (it is JsonPrimitive) it.content else it.toString() }
                else -> element.toString()
            }
        }
    }

    private fun formatYuanFromCents(cents: Int): String {
        val yuan = cents / 100.0
        return formatCleanDouble(yuan)
    }

    private fun formatCleanDouble(v: Double): String {
        return if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }
}
