package com.starksky16.mistake_print.state

import com.starksky16.mistake_print.profiles.PaperProfile
import com.starksky16.mistake_print.profiles.ProfileStore
import com.starksky16.mistake_print.profiles.ThinLinePreset
import com.starksky16.mistake_print.profiles.applyThinLinePreset
import com.starksky16.mistake_print.profiles.builtInProfileById
import com.starksky16.mistake_print.profiles.detectThinLinePreset
import com.starksky16.mistake_print.profiles.kPaperangP1Default
import java.io.File

/** 当前生效的机型档案：内存态 + 落盘（计划 §5.5、P3 提交 3「状态共享」）。
 *
 * 不引第三方状态库：用 Kotlin 属性 + 监听回调替代 Flutter 的 `ChangeNotifier`，
 * 出图与预览页只需要「拿到当前档案」与「被通知重建」这两件事。
 * 监听器在通知时同步回调，语义对应 `ChangeNotifier.notifyListeners()`。 */
class ProfileController(
    val store: ProfileStore,
) {
    /** 按应用传入的存档文件路径构造，与 Android 侧 `MainActivity` 的调用对齐。
     *
     * [prefsFile] 保留以兼容两文件调用，界面偏好由 `AppPrefsStore` 单独持有。 */
    constructor(profileFile: File, prefsFile: File) : this(
        ProfileStore(profileFile.parentFile ?: File(".")),
    )

    private var _profile: PaperProfile = kPaperangP1Default
    private var _loaded = false
    private val listeners = mutableListOf<() -> Unit>()

    /** 当前档案。首次 [load] 之前是保守默认值，默认档案拿来就能直接出图。 */
    val profile: PaperProfile
        get() = _profile

    /** 当前档案对应的细线增强档位；裸参数被改过则为 null（自定义）。 */
    val thinLinePreset: ThinLinePreset?
        get() = detectThinLinePreset(_profile)

    /** 是否已从存档读过一次。开发者模式用它区分「还没读」与「读出来就是默认值」。 */
    val isLoaded: Boolean
        get() = _loaded

    /** 注册状态变更监听；与 [removeListener] 成对使用。 */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** 通知所有监听者；按注册顺序回调，与 `ChangeNotifier` 一致。 */
    private fun notifyListeners() {
        for (listener in listeners.toList()) {
            listener()
        }
    }

    /** 读存档。仓储层的降级（缺文件 / 内容坏）在 [ProfileStore] 里做完，这里不重复。 */
    fun load() {
        _profile = store.load()
        _loaded = true
        notifyListeners()
    }

    /** 换一份档案并落盘。
     *
     * 先通知后落盘：界面立刻响应，写文件失败时异常抛给调用方去提示用户
     * （内存态仍然是用户刚选的值，不会出现「点了没反应」）。 */
    fun update(profile: PaperProfile) {
        _profile = profile
        notifyListeners()
        store.save(profile)
    }

    /** 按档位展开裸参数（档位表是唯一真相，见 `presets.dart`）。 */
    fun setThinLinePreset(preset: ThinLinePreset) =
        update(applyThinLinePreset(_profile, preset))

    /** 一键回出厂默认（开发者模式顶栏的「重置」）。
     *
     * 回到**当前机型**的内置预设：P2 用户调乱参数后重置不应被静默切回 P1。
     * 当前档案不属于任何内置机型（自定义档案）时回落 P1 出厂默认。 */
    fun resetToDefault() =
        update(builtInProfileById(_profile.id) ?: kPaperangP1Default)
}
