package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AuthSource
import ai.kubedroid.core.agentbridge.ConfiguredProviderCatalog
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef

/**
 * P1.2/P1.3: the unified picker's merge — engine list first, the
 * no-login free catalog alongside, and a curated fallback for every
 * configured API key (so a saved Gemini key always shows a
 * `Gemini (API)` group even while the restarted serve boots). Live
 * entries win over curated copies of the same provider+id; API-key
 * models get their honest group header. Never silently empty when any
 * source has content. Pure — unit tested.
 */
fun mergeModelLists(
    engineModels: List<ModelRef>,
    freeModels: List<ModelRef>,
    curatedModels: List<ModelRef>,
): List<ModelRef> {
    val merged = LinkedHashMap<String, ModelRef>()
    for (model in engineModels) merged.putIfAbsent("${model.provider}/${model.id}", model)
    for (model in freeModels) merged.putIfAbsent("${model.provider}/${model.id}", model)
    for (model in curatedModels) merged.putIfAbsent("${model.provider}/${model.id}", model)
    return merged.values
        .sortedByDescending { it.provider == FreeModelCatalog.PROVIDER }
        .map { model ->
            if (model.authSource == AuthSource.API_KEY && model.groupLabel == null) {
                model.copy(groupLabel = ConfiguredProviderCatalog.groupLabelFor(model))
            } else {
                model
            }
        }
}
