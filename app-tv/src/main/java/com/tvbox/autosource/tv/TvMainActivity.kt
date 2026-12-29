package com.tvbox.autosource.tv

import android.os.Bundle
import android.widget.Toast
import androidx.leanback.app.GuidedStepSupportFragment
import androidx.leanback.widget.GuidanceStylist
import androidx.leanback.widget.GuidedAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** TV 端主界面：Leanback 引导页，遥控器可操作 */
class TvMainActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            GuidedStepSupportFragment.addAsRoot(this, MainFragment(), android.R.id.content)
        }
    }

    class MainFragment : GuidedStepSupportFragment() {
        private var onlyYear = true

        override fun onCreateGuidance(savedInstanceState: Bundle?): GuidanceStylist.Guidance {
            val r = requireContext().resources
            return GuidanceStylist.Guidance(
                r.getString(R.string.app_name),
                "后台自动搜寻本年度可用的多仓接口与直播源，验证后保留 10 个并自动配置",
                "TVBox 源助手",
                null
            )
        }

        override fun onCreateActions(actions: MutableList<GuidedAction>, savedInstanceState: Bundle?) {
            actions.add(GuidedAction.Builder(requireContext())
                .id(ACTION_TOGGLE_YEAR).title("仅本年度公布的接口").checked(true).checkSetId(GuidedAction.CHECKBOX_CHECK_SET_ID).build())
            actions.add(GuidedAction.Builder(requireContext())
                .id(ACTION_BACKGROUND).title("后台自动搜寻").description("后台运行，完成后自动写入配置").build())
            actions.add(GuidedAction.Builder(requireContext())
                .id(ACTION_FOREGROUND).title("立即搜寻").description("前台显示进度").build())
            actions.add(GuidedAction.Builder(requireContext())
                .id(ACTION_STATUS).title("上次结果").description(TvConfigStore.loadSummary(requireContext())).editable(false).build())
            actions.add(GuidedAction.Builder(requireContext())
                .id(ACTION_EXPORT).title("导出配置路径").description(TvConfigStore.getConfigPath(requireContext())).build())
        }

        override fun onGuidedActionClicked(action: GuidedAction) {
            when (action.id) {
                ACTION_TOGGLE_YEAR -> {
                    onlyYear = action.isChecked
                }
                ACTION_BACKGROUND -> {
                    TvSearchService.start(requireContext(), onlyYear)
                    Toast.makeText(requireContext(), "已在后台开始搜寻", Toast.LENGTH_SHORT).show()
                }
                ACTION_FOREGROUND -> runForeground()
            }
        }

        private fun runForeground() {
            val ctx = requireContext()
            val statusAction = findActionById(ACTION_STATUS)
            CoroutineScope(Dispatchers.Main).launch {
                statusAction?.description = "搜寻中…"
                notifyActionChanged(statusAction)
                val result = TvSearchEngineHolder.run(ctx, onlyYear) { p ->
                    CoroutineScope(Dispatchers.Main).launch {
                        statusAction?.description = "${p.stage}: ${p.message}"
                        notifyActionChanged(statusAction)
                    }
                }
                statusAction?.description = if (result == null) "搜寻失败" else "保留 ${result.keptCount} 个有效接口"
                notifyActionChanged(statusAction)
                Toast.makeText(ctx, statusAction?.description, Toast.LENGTH_LONG).show()
            }
        }

        companion object {
            private const val ACTION_TOGGLE_YEAR = 1L
            private const val ACTION_BACKGROUND = 2L
            private const val ACTION_FOREGROUND = 3L
            private const val ACTION_STATUS = 4L
            private const val ACTION_EXPORT = 5L
        }
    }
}
