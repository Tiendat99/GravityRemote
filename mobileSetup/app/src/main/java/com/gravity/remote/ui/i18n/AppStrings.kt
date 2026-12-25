package com.gravity.remote.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ThemePreference
import java.util.Locale

interface AppStrings {
    val isVietnamese: Boolean

    // App & Views
    val appName: String
    val viewChat: String
    val viewPcs: String
    val viewDiff: String
    val viewUsage: String
    val viewSettings: String
    val backToChat: String
    val approveBannerAction: String
    val syncingHistoryToast: String
    val navigationMenuPane: String

    // Top bar & Hero
    val tapToConnectPc: String
    val openHistoryCd: String
    val openDiffCd: String
    val newChatCd: String
    val heroWelcomeNoPc: String
    val heroSubtitleNoPc: String
    val scanQr: String
    val findPc: String
    val heroGreeting: String
    val noProjectSelected: String
    val wakePc: String
    val starterStatusLabel: String
    val starterStatusPrompt: String
    val starterTestLabel: String
    val starterTestPrompt: String
    val starterReviewLabel: String
    val starterReviewPrompt: String
    val starterExplainLabel: String
    val starterExplainPrompt: String

    // Composer & Tools
    val composerPlaceholderNoPc: String
    val composerPlaceholder: String
    val attachToolsCd: String
    val voiceInputCd: String
    val voicePromptTitle: String
    val voiceNotSupported: String
    val stopCd: String
    val sendCd: String
    val removeImageCd: String
    val photoReadError: String
    val toolsSheetTitle: String
    val photoLibrary: String
    val takePhoto: String
    val insertFileRef: String
    val slashCommands: String
    val projectTasks: String
    val enabledMcpsPrefix: String
    val contextPctSuffix: String

    // Chat items & 1-line activity
    val copiedToast: String
    val copyCd: String
    val copyCodeCd: String
    val scrollToBottom: String
    val waitingConnection: String
    val imageAttached: String
    val activityThinkingNow: String
    val activityExecutingNow: String
    val activityThoughtDone: String
    fun activityDoneSteps(n: Int): String
    val activitySheetTitle: String
    val activityThoughtSection: String
    val activityStepDone: String
    val activityStepRunning: String
    val activityStepError: String

    // Drawer
    val syncHistoryCd: String
    val toggleThemeCd: String
    val newChatButton: String
    val searchHistoryPlaceholder: String
    val filterAll: String
    val filterThisProject: String
    val filterThisPc: String
    val groupByProject: String
    val groupByDate: String
    val emptyHistoryNoPc: String
    val emptyHistory: String
    val defaultConvTitle: String
    val freeLabel: String
    val deleteConvCd: String
    val dateToday: String
    val dateYesterday: String
    val dateLast7Days: String
    val dateOlder: String
    val navProjects: String
    val navPcs: String
    val navDiff: String
    val navUsage: String
    val navSettings: String
    val pcNotConnectedHint: String
    val statusOnline: String
    val statusOffline: String
    val originDesktop: String
    val originCli: String
    val originMobile: String

    // Approval
    val approvalBadge: String
    val approvalDefaultTitle: String
    val hideDetail: String
    val showDetailJson: String
    val allowOnce: String
    val allowAlways: String
    val deny: String

    // PC Fleet Screen
    val noLanSubnet: String
    val addManualCd: String
    val scanWifiCd: String
    val scanningWifi: String
    val noPcFoundTitle: String
    val noPcFoundBody: String
    val rescanWifi: String
    fun pcProjectsCount(n: Int): String
    fun pcPendingAlerts(n: Int): String
    val pcNeedsRepair: String
    val openChatAction: String
    val selectPcAction: String
    val changePinAction: String
    val pairPinAction: String
    val manageProjectsAction: String
    val pairedDevicesAction: String
    val editAction: String
    val deleteAction: String
    val moreActionsCd: String
    fun pairedDevicesTitle(name: String): String
    val noDevicesData: String
    val revokeCd: String
    val closeAction: String
    val invalidQrToast: String
    fun pairedPcToast(name: String): String
    fun qrPairFailedToast(msg: String): String
    fun pairDialogTitle(name: String): String
    val pin6DigitsLabel: String
    val connectingLabel: String
    val connectAction: String
    val cancelAction: String
    val manualPcTitle: String
    val urlOrIpPortLabel: String
    val aliasOptionalLabel: String
    val pin6ShortLabel: String
    val pairingLabel: String
    val pairAction: String
    val editPcTitle: String
    val displayNameLabel: String
    val tailscaleUrlLabel: String
    val pcIconLabel: String
    val manageOrAddPcsAction: String
    val selectPcAccountHint: String
    val repairPinBtn: String
    val tokenSectionTitle: String
    val switchAccountCd: String
    val emptyHistoryForPc: String
    val saveAction: String

    // Project Manager Sheet
    val projectManagerTitle: String
    val projectManagerSub: String
    val addAction: String
    val needOnlinePcForProjects: String
    val searchProjectPlaceholder: String
    fun projectsOnPc(name: String, n: Int): String
    val noMatchingProjects: String
    val pinnedBadge: String
    val pinProjectCd: String
    val editProjectCd: String
    val removeProjectCd: String
    fun openSessionsCount(n: Int): String
    val desktopWorkspacesTitle: String
    val rescanDesktopCd: String
    val noExtraDesktopWorkspaces: String
    fun allDesktopWorkspacesSynced(n: Int): String
    fun convCountSuffix(n: Int): String
    val importAction: String
    fun importedProjectToast(name: String): String
    val importProjectError: String
    fun addedProjectToast(name: String): String
    fun updatedProjectToast(name: String): String
    fun removeProjectConfirmTitle(name: String): String
    fun removeProjectConfirmBody(name: String): String
    val removeAction: String
    fun removedProjectToast(name: String): String
    val removeProjectError: String
    fun addProjectDialogTitle(name: String): String
    val folderPathLabel: String
    val createFolderIfMissing: String
    val initGitRepo: String
    val savingLabel: String
    val addProjectAction: String
    val editProjectDialogTitle: String
    val pcPathLabel: String
    val defaultModeForProject: String
    val defaultModelForProject: String
    val followGlobalDefault: String

    // Quick Switcher & Session Control
    val quickSwitcherTitle: String
    val quickSwitcherPlaceholder: String
    val desktopSection: String
    val filteringAllPcs: String
    val showAllPcs: String
    fun projectsOnPcShort(name: String): String
    val manageProjectsShort: String
    fun conversationsCount(n: Int): String
    val noMatchingConversations: String
    val runningBadge: String
    val notImportedBadge: String
    val sessionControlTitle: String
    val pcSection: String
    val projectSection: String
    val addEditProjectAction: String
    val noProjectsOnDesktopHint: String
    val modelSection: String
    val modeSection: String
    val rulesSection: String

    // Diff & File Viewer
    fun branchLabel(branch: String): String
    val wrapLinesCd: String
    val refreshCd: String
    fun tabChanges(n: Int): String
    fun tabFiles(n: Int): String
    val gitStageAll: String
    val gitCommitBtn: String
    val gitPullBtn: String
    val gitPushBtn: String
    val pullDoneToast: String
    val pullErrorToast: String
    val allFilesChip: String
    val loadingDiff: String
    val noUncommittedChanges: String
    val askAiAboutFile: String
    fun askAiPromptForFile(path: String): String
    val searchFilesPlaceholder: String
    val cannotReadFileToast: String
    fun gitCommitTitle(name: String): String
    val commitMessageLabel: String
    val commitSuccessToast: String
    val commitErrorToast: String
    val gitPushConfirmTitle: String
    fun gitPushConfirmBody(name: String): String
    val pushSuccessToast: String
    val pushErrorToast: String

    // Quota & Sessions Screen
    val noConnectedPcTitle: String
    val scanAndSelectPc: String
    val needsRepairBadge: String
    val authenticatedBadge: String
    fun antigravityCliLabel(v: String): String
    fun tokenExpiryLabel(t: String): String
    val unknownLabel: String
    fun openAcpSessions(n: Int): String
    val allPcsChip: String
    val thisPcOnlyChip: String
    val noRunningAcpSessions: String
    val defaultSessionTitle: String
    val closeSessionBtn: String
    val modelQuotaTitle: String
    val refreshUsageCd: String
    val disabledLabel: String
    fun resetLabel(t: String): String
    val noUsageData: String
    val loadingUsageData: String
    val hideRawUsage: String
    val showRawUsage: String
    fun availableModelsTitle(n: Int): String
    val reloadModelsCd: String
    val defaultBadge: String
    val chatNowBtn: String

    // Settings Screen
    val settingsAppearance: String
    val settingsLanguage: String
    val langSystem: String
    val langVi: String
    val langEn: String
    val settingsUpdates: String
    fun currentVersionLabel(v: String, code: Int): String
    val updateManualHint: String
    val checkingUpdates: String
    val downloadAndInstallApk: String
    val viewOnGithub: String
    fun downloadingApk(name: String, pct: String): String
    fun needUnknownSourcesPerm(v: String): String
    val grantPermAndInstall: String
    fun readyToInstallApk(v: String): String
    val openApkInstaller: String
    val checkForUpdatesBtn: String
    val githubReleasesBtn: String
    val settingsDefaultMode: String
    val settingsRules: String
    val rulesDesc: String
    val addPersonalRuleBtn: String
    val addRuleDialogTitle: String
    val ruleTitleLabel: String
    val rulePromptLabel: String
    val settingsNotifications: String
    val toggleBackgroundMonitor: String
    val toggleVibrateApproval: String
    val toggleSoundApproval: String
    val toggleVibrateComplete: String
    val toggleKeepScreenAwake: String
    val settingsNetworkCode: String
    val toggleAutoScan: String
    val tcpPortsLabel: String
    val savePortsAndScanBtn: String
    val savedPortsToast: String
    fun codeFontSizeLabel(sp: Int): String
    val settingsHostInfo: String
    fun manageProjectsOnPcBtn(n: Int): String
    val noPcSelected: String

    // QR Scanner
    val qrTitle: String
    val qrSubtitle: String
    val qrNeedCamera: String
    val qrGrantCamera: String

    // Modes & Themes
    val themeSystem: String
    val themeLight: String
    val themeDark: String

    // Coordinator / Notifier / Updater
    val notifMonitorTitle: String
    val notifMonitorDesc: String
    val notifApprovalTitle: String
    val notifApprovalDesc: String
    val notifEventsTitle: String
    val notifEventsDesc: String
    val notifWaitingPc: String
    val notifPowerSaveSleep: String
    fun notifMonitoringSessions(n: Int): String
    fun notifPendingAndOnline(pending: Int, online: Int): String
    fun notifTurnCompleteTitle(pc: String): String
    fun notifTurnCompleteBody(proj: String): String
    val errCannotConnectPc: String
    val errInvalidUrl: String
    val errInvalidPcAddress: String
    val errInvalidPin: String
    val errNoPcSelected: String
    val errPcNotFound: String
    val errTokenExpired: String
    fun errNoMacAddress(name: String): String
    fun errWolFailed(msg: String): String
    fun toastWolSent(name: String): String
    val errOpenConversation: String
    fun errScanDesktopProjects(msg: String): String
    val errOpenProject: String
    fun errFetchUsage(msg: String): String
    fun errFetchModels(msg: String): String
    val toastDeviceRevoked: String
    fun errPatchSession(msg: String): String
    fun errCreateSession(msg: String): String
    val errSendApprovalWs: String
    val noticeAllowedOnce: String
    val noticeAllowedAlways: String
    val noticeDenied: String
    fun attachedImagesLabel(n: Int): String
    val genericError: String

    fun themeLabel(pref: ThemePreference): String = when (pref) {
        ThemePreference.SYSTEM -> themeSystem
        ThemePreference.LIGHT -> themeLight
        ThemePreference.DARK -> themeDark
    }

    fun modeShortLabel(mode: AgentMode): String = if (isVietnamese) {
        when (mode) {
            AgentMode.DEFAULT -> "An toàn"
            AgentMode.PLAN -> "Kế hoạch"
            AgentMode.ACCEPT_EDITS -> "Tự sửa tệp"
            AgentMode.AUTO -> "Tự động"
        }
    } else {
        when (mode) {
            AgentMode.DEFAULT -> "Safe"
            AgentMode.PLAN -> "Plan"
            AgentMode.ACCEPT_EDITS -> "Accept edits"
            AgentMode.AUTO -> "Auto"
        }
    }

    fun modeLabel(mode: AgentMode): String = if (isVietnamese) {
        when (mode) {
            AgentMode.DEFAULT -> "Mặc định (An toàn)"
            AgentMode.PLAN -> "Lập kế hoạch"
            AgentMode.ACCEPT_EDITS -> "Tự động chấp nhận sửa tệp"
            AgentMode.AUTO -> "Tự động hoàn toàn"
        }
    } else {
        when (mode) {
            AgentMode.DEFAULT -> "Default (Safe)"
            AgentMode.PLAN -> "Plan"
            AgentMode.ACCEPT_EDITS -> "Accept edits"
            AgentMode.AUTO -> "Auto (Skip confirm)"
        }
    }

    fun modeDescription(mode: AgentMode): String = if (isVietnamese) {
        when (mode) {
            AgentMode.DEFAULT -> "Hỏi xác nhận trên điện thoại trước khi chạy lệnh hoặc sửa tệp."
            AgentMode.PLAN -> "Ưu tiên phân tích và lập kế hoạch trước khi chỉnh sửa mã nguồn."
            AgentMode.ACCEPT_EDITS -> "Tự động cho phép sửa tệp trong dự án, vẫn hỏi khi chạy lệnh."
            AgentMode.AUTO -> "Tự động phê duyệt mọi thao tác. Chỉ dùng trong môi trường tin cậy."
        }
    } else {
        when (mode) {
            AgentMode.DEFAULT -> "Ask for confirmation on your phone before running commands or editing files."
            AgentMode.PLAN -> "Analyze and propose a plan before editing source code."
            AgentMode.ACCEPT_EDITS -> "Automatically approve file edits in the workspace; still ask for commands."
            AgentMode.AUTO -> "Automatically approve all actions. Use only in trusted environments."
        }
    }

    fun sessionStatusLabel(status: String): String = when (status.lowercase()) {
        "running" -> if (isVietnamese) "Đang chạy" else "Running"
        "cancelling" -> if (isVietnamese) "Đang dừng" else "Cancelling"
        "idle", "ready" -> if (isVietnamese) "Sẵn sàng" else "Ready"
        "completed", "done" -> if (isVietnamese) "Hoàn tất" else "Completed"
        "dormant" -> if (isVietnamese) "Tạm nghỉ" else "Dormant"
        "closed" -> if (isVietnamese) "Đã đóng" else "Closed"
        "error", "failed" -> if (isVietnamese) "Lỗi" else "Error"
        else -> status
    }

    fun originLabel(kind: String): String = when (kind) {
        "desktop" -> originDesktop
        "cli" -> originCli
        else -> originMobile
    }

    fun ruleTitle(id: String, fallback: String): String = if (isVietnamese) {
        when (id) {
            "concise_vi" -> "Trả lời ngắn gọn (Tiếng Việt)"
            "verify_first" -> "Kiểm tra & chạy thử sau khi sửa"
            "explain_diff" -> "Giải thích rõ mọi thay đổi"
            else -> fallback
        }
    } else {
        when (id) {
            "concise_vi" -> "Concise replies (Vietnamese)"
            "verify_first" -> "Verify & test after edits"
            "explain_diff" -> "Explain all changes clearly"
            else -> fallback
        }
    }

    fun slashDescription(id: String, fallback: String): String = if (isVietnamese) {
        when (id) {
            "usage" -> "Kiểm tra hạn mức sử dụng mô hình"
            "plan" -> "Lập kế hoạch chi tiết trước khi viết mã"
            "review" -> "Kiểm tra thay đổi và tìm lỗi tiềm ẩn"
            "test" -> "Chạy bộ kiểm thử và phân tích lỗi"
            "status" -> "Tóm tắt trạng thái Git và dự án"
            else -> fallback
        }
    } else {
        when (id) {
            "usage" -> "Check model usage quota"
            "plan" -> "Create a detailed plan before coding"
            "review" -> "Review git diff and spot potential bugs"
            "test" -> "Run tests and analyze failures"
            "status" -> "Summarize git and workspace status"
            else -> fallback
        }
    }

    companion object {
        fun resolve(language: AppLanguage, locale: Locale = Locale.getDefault()): AppStrings {
            val useVi = when (language) {
                AppLanguage.VI -> true
                AppLanguage.EN -> false
                AppLanguage.SYSTEM -> locale.language.equals("vi", ignoreCase = true)
            }
            return if (useVi) ViStrings else EnStrings
        }
    }
}

object ViStrings : AppStrings {
    override val isVietnamese = true
    override val appName = "Gravity Remote"
    override val viewChat = "Cockpit"
    override val viewPcs = "Máy tính & Kết nối"
    override val viewDiff = "Thay đổi & Tệp"
    override val viewUsage = "Hạn mức & Phiên"
    override val viewSettings = "Cài đặt"
    override val backToChat = "Quay lại trò chuyện"
    override val approveBannerAction = "Duyệt"
    override val syncingHistoryToast = "Đang đồng bộ lịch sử từ máy tính..."
    override val navigationMenuPane = "Bảng điều hướng"
    override val tapToConnectPc = "Chạm để kết nối máy tính"
    override val openHistoryCd = "Mở lịch sử trò chuyện"
    override val openDiffCd = "Xem thay đổi và tệp"
    override val newChatCd = "Cuộc trò chuyện mới"
    override val heroWelcomeNoPc = "Buồng lái Máy trạm AI Đa Hãng"
    override val heroSubtitleNoPc = "Claude Code · Codex · Antigravity — Quét mã QR trên PC để điều khiển LAN / Iroh E2EE."
    override val scanQr = "Quét mã QR"
    override val findPc = "Tìm máy tính"
    override val heroGreeting = "Chọn việc cho máy trạm"
    override val noProjectSelected = "Chưa chọn dự án"
    override val wakePc = "Đánh thức máy tính"
    override val starterStatusLabel = "Tóm tắt trạng thái Git"
    override val starterStatusPrompt = "Kiểm tra git status, các thay đổi chưa commit và tóm tắt hiện trạng dự án."
    override val starterTestLabel = "Chạy kiểm thử dự án"
    override val starterTestPrompt = "Chạy toàn bộ bộ kiểm thử hiện tại và phân tích lỗi nếu có."
    override val starterReviewLabel = "Kiểm tra lỗi các tệp đang sửa"
    override val starterReviewPrompt = "Kiểm tra git diff hiện tại, tìm lỗi tiềm ẩn và đề xuất cải thiện."
    override val starterExplainLabel = "Tóm tắt cấu trúc dự án"
    override val starterExplainPrompt = "Hãy giải thích ngắn gọn cấu trúc chính của dự án này."
    override val composerPlaceholderNoPc = "Kết nối máy tính để nhắn tin..."
    override val composerPlaceholder = "Giao việc cho AI agent..."
    override val attachToolsCd = "Đính kèm và công cụ"
    override val voiceInputCd = "Nhập bằng giọng nói"
    override val voicePromptTitle = "Nói yêu cầu cho AI agent"
    override val voiceNotSupported = "Thiết bị không hỗ trợ nhập giọng nói"
    override val stopCd = "Dừng"
    override val sendCd = "Gửi"
    override val removeImageCd = "Gỡ ảnh"
    override val photoReadError = "Không đọc được ảnh đã chọn"
    override val toolsSheetTitle = "Đính kèm & Công cụ"
    override val photoLibrary = "Thư viện ảnh"
    override val takePhoto = "Chụp ảnh"
    override val insertFileRef = "Chèn tệp (@)"
    override val slashCommands = "Lệnh nhanh (/)"
    override val projectTasks = "Tác vụ dự án"
    override val enabledMcpsPrefix = "MCP đang bật: "
    override val contextPctSuffix = "% ngữ cảnh"
    override val copiedToast = "Đã sao chép"
    override val copyCd = "Sao chép"
    override val copyCodeCd = "Sao chép mã"
    override val scrollToBottom = "Xuống cuối"
    override val waitingConnection = "Đang chờ kết nối..."
    override val imageAttached = "Có ảnh đính kèm"
    override val activityThinkingNow = "Đang suy luận..."
    override val activityExecutingNow = "Đang thực thi..."
    override val activityThoughtDone = "Đã suy luận"
    override fun activityDoneSteps(n: Int) = "Đã thực thi · $n bước"
    override val activitySheetTitle = "Chi tiết thực thi"
    override val activityThoughtSection = "Suy luận"
    override val activityStepDone = "Hoàn tất"
    override val activityStepRunning = "Đang chạy"
    override val activityStepError = "Lỗi"
    override val syncHistoryCd = "Đồng bộ lịch sử"
    override val toggleThemeCd = "Đổi giao diện Sáng/Tối"
    override val newChatButton = "Cuộc trò chuyện mới"
    override val searchHistoryPlaceholder = "Tìm cuộc trò chuyện..."
    override val filterAll = "Tất cả"
    override val filterThisProject = "Dự án này"
    override val filterThisPc = "Máy này"
    override val groupByProject = "Theo dự án"
    override val groupByDate = "Theo ngày"
    override val emptyHistoryNoPc = "Kết nối máy tính để đồng bộ các cuộc trò chuyện."
    override val emptyHistory = "Chưa có lịch sử trò chuyện."
    override val defaultConvTitle = "Cuộc trò chuyện"
    override val freeLabel = "Chung"
    override val deleteConvCd = "Xóa cuộc trò chuyện"
    override val dateToday = "Hôm nay"
    override val dateYesterday = "Hôm qua"
    override val dateLast7Days = "7 ngày qua"
    override val dateOlder = "Cũ hơn"
    override val navProjects = "Quản lý dự án"
    override val navPcs = "Máy tính & Kết nối"
    override val navDiff = "Thay đổi & Tệp"
    override val navUsage = "Hạn mức & Phiên"
    override val navSettings = "Cài đặt"
    override val pcNotConnectedHint = "Chưa kết nối · Quét mã QR"
    override val statusOnline = "Trực tuyến"
    override val statusOffline = "Ngoại tuyến"
    override val originDesktop = "Máy tính"
    override val originCli = "Dòng lệnh"
    override val originMobile = "Điện thoại"
    override val approvalBadge = "Cần phê duyệt"
    override val approvalDefaultTitle = "Phê duyệt thao tác"
    override val hideDetail = "Ẩn chi tiết"
    override val showDetailJson = "Xem chi tiết kỹ thuật"
    override val allowOnce = "Cho phép"
    override val allowAlways = "Luôn cho"
    override val deny = "Từ chối"
    override val noLanSubnet = "Chưa có mạng Wi-Fi LAN"
    override val addManualCd = "Thêm thủ công"
    override val scanWifiCd = "Quét Wi-Fi"
    override val scanningWifi = "Đang tìm máy tính trong Wi-Fi..."
    override val noPcFoundTitle = "Chưa tìm thấy máy tính"
    override val noPcFoundBody = "Hãy bật Gravity Remote trên máy tính và dùng chung mạng Wi-Fi (hoặc nhập địa chỉ Tailscale)."
    override val rescanWifi = "Quét lại Wi-Fi"
    override fun pcProjectsCount(n: Int) = "$n dự án"
    override fun pcPendingAlerts(n: Int) = "$n chờ duyệt"
    override val pcNeedsRepair = "Cần quét lại mã QR"
    override val openChatAction = "Mở trò chuyện"
    override val selectPcAction = "Chọn máy tính này"
    override val changePinAction = "Ghép lại QR"
    override val pairPinAction = "Ghép đôi bằng mã PIN 6 số"
    override val manageProjectsAction = "Quản lý dự án"
    override val pairedDevicesAction = "Thiết bị đã ghép"
    override val editAction = "Chỉnh sửa"
    override val deleteAction = "Xóa máy tính"
    override val moreActionsCd = "Thêm tùy chọn"
    override fun pairedDevicesTitle(name: String) = "Thiết bị đã ghép · $name"
    override val noDevicesData = "Chưa có thiết bị nào được ghép."
    override val revokeCd = "Thu hồi quyền"
    override val closeAction = "Đóng"
    override val invalidQrToast = "Mã QR không đúng định dạng Gravity Remote"
    override fun pairedPcToast(name: String) = "Đã ghép đôi $name"
    override fun qrPairFailedToast(msg: String) = "Ghép đôi QR lỗi: $msg"
    override fun pairDialogTitle(name: String) = "Ghép đôi với $name"
    override val pin6DigitsLabel = "Mã PIN 6 chữ số trên máy tính"
    override val connectingLabel = "Đang kết nối..."
    override val connectAction = "Kết nối"
    override val cancelAction = "Hủy"
    override val manualPcTitle = "Thêm máy tính thủ công"
    override val urlOrIpPortLabel = "Địa chỉ hoặc IP:Cổng"
    override val aliasOptionalLabel = "Tên gợi nhớ (tùy chọn)"
    override val pin6ShortLabel = "Mã PIN 6 số"
    override val pairingLabel = "Đang ghép..."
    override val pairAction = "Ghép đôi"
    override val editPcTitle = "Chỉnh sửa máy tính"
    override val displayNameLabel = "Tên hiển thị"
    override val tailscaleUrlLabel = "Địa chỉ Tailscale (100.x.y.z:8765)"
    override val pcIconLabel = "Biểu tượng máy tính"
    override val manageOrAddPcsAction = "Thêm / Quản lý máy tính"
    override val selectPcAccountHint = "Chạm để chọn hoặc ghép nối PC"
    override val repairPinBtn = "Ghép lại QR"
    override val tokenSectionTitle = "Tài khoản & Token kết nối"
    override val switchAccountCd = "Chuyển tài khoản máy tính"
    override val emptyHistoryForPc = "Máy tính này chưa có cuộc trò chuyện nào."
    override val saveAction = "Lưu"
    override val projectManagerTitle = "Quản lý dự án"
    override val projectManagerSub = "Thêm, sửa, ghim hoặc đồng bộ từ các AI CLI trên máy tính"
    override val addAction = "Thêm"
    override val needOnlinePcForProjects = "Hãy chọn một máy tính đang trực tuyến để quản lý dự án."
    override val searchProjectPlaceholder = "Tìm dự án theo tên hoặc đường dẫn..."
    override fun projectsOnPc(name: String, n: Int) = "Dự án trên $name ($n)"
    override val noMatchingProjects = "Không có dự án khớp tìm kiếm."
    override val pinnedBadge = "Ghim"
    override val pinProjectCd = "Ghim dự án"
    override val editProjectCd = "Sửa dự án"
    override val removeProjectCd = "Gỡ dự án"
    override fun openSessionsCount(n: Int) = "$n phiên mở"
    override val desktopWorkspacesTitle = "Từ AI CLI trên máy tính"
    override val rescanDesktopCd = "Quét lại"
    override val noExtraDesktopWorkspaces = "Không có thêm thư mục làm việc nào chưa đồng bộ."
    override fun allDesktopWorkspacesSynced(n: Int) = "Tất cả $n thư mục từ AI CLI đã được đồng bộ."
    override fun convCountSuffix(n: Int) = "$n hội thoại"
    override val importAction = "Nhập"
    override fun importedProjectToast(name: String) = "Đã nhập dự án $name"
    override val importProjectError = "Lỗi nhập dự án"
    override fun addedProjectToast(name: String) = "Đã thêm dự án $name"
    override fun updatedProjectToast(name: String) = "Đã cập nhật $name"
    override fun removeProjectConfirmTitle(name: String) = "Gỡ dự án '$name'?"
    override fun removeProjectConfirmBody(name: String) = "Thao tác này chỉ gỡ khỏi danh sách quản lý trên $name, không xóa tệp trên ổ đĩa."
    override val removeAction = "Gỡ"
    override fun removedProjectToast(name: String) = "Đã gỡ $name"
    override val removeProjectError = "Lỗi gỡ dự án"
    override fun addProjectDialogTitle(name: String) = "Thêm dự án trên $name"
    override val folderPathLabel = "Đường dẫn thư mục trên máy tính"
    override val createFolderIfMissing = "Tạo thư mục nếu chưa có"
    override val initGitRepo = "Khởi tạo kho Git (git init)"
    override val savingLabel = "Đang lưu..."
    override val addProjectAction = "Thêm dự án"
    override val editProjectDialogTitle = "Sửa dự án"
    override val pcPathLabel = "Đường dẫn trên máy tính"
    override val defaultModeForProject = "Chế độ mặc định cho dự án"
    override val defaultModelForProject = "Mô hình mặc định cho dự án"
    override val followGlobalDefault = "Theo cài đặt chung"
    override val quickSwitcherTitle = "Chuyển nhanh"
    override val quickSwitcherPlaceholder = "Tìm máy tính, dự án hoặc cuộc trò chuyện..."
    override val desktopSection = "Máy tính"
    override val filteringAllPcs = "Đang xem: Tất cả"
    override val showAllPcs = "Xem tất cả"
    override fun projectsOnPcShort(name: String) = "Dự án trên $name"
    override val manageProjectsShort = "Quản lý"
    override fun conversationsCount(n: Int) = "Cuộc trò chuyện ($n)"
    override val noMatchingConversations = "Không có cuộc trò chuyện phù hợp."
    override val runningBadge = "Đang chạy"
    override val notImportedBadge = "Chưa nhập"
    override val sessionControlTitle = "Không gian làm việc & Mô hình"
    override val pcSection = "Máy tính"
    override val projectSection = "Dự án"
    override val addEditProjectAction = "Quản lý dự án"
    override val noProjectsOnDesktopHint = "Chưa có dự án nào trên máy tính này. Nhấn \"Quản lý dự án\" để nhập hoặc tạo mới."
    override val modelSection = "Mô hình AI"
    override val modeSection = "Chế độ thực thi"
    override val rulesSection = "Quy tắc đính kèm"
    override fun branchLabel(branch: String) = "Nhánh: $branch"
    override val wrapLinesCd = "Xuống dòng tự động"
    override val refreshCd = "Làm mới"
    override fun tabChanges(n: Int) = "Thay đổi ($n)"
    override fun tabFiles(n: Int) = "Tệp dự án ($n)"
    override val gitStageAll = "Chọn tất cả"
    override val gitCommitBtn = "Commit..."
    override val gitPullBtn = "Kéo về"
    override val gitPushBtn = "Đẩy lên..."
    override val pullDoneToast = "Đã kéo cập nhật xong"
    override val pullErrorToast = "Lỗi khi kéo cập nhật"
    override val allFilesChip = "Tất cả"
    override val loadingDiff = "Đang tải thay đổi Git..."
    override val noUncommittedChanges = "Không có thay đổi chưa commit trong dự án này."
    override val askAiAboutFile = "Hỏi AI"
    override fun askAiPromptForFile(path: String) = "Hãy xem xét và giải thích tệp @$path giúp tôi."
    override val searchFilesPlaceholder = "Tìm tệp trong dự án..."
    override val cannotReadFileToast = "Không đọc được tệp"
    override fun gitCommitTitle(name: String) = "Commit ($name)"
    override val commitMessageLabel = "Nội dung commit"
    override val commitSuccessToast = "Commit thành công"
    override val commitErrorToast = "Commit thất bại"
    override val gitPushConfirmTitle = "Xác nhận đẩy mã nguồn"
    override fun gitPushConfirmBody(name: String) = "Đẩy các commit hiện tại của $name lên kho lưu trữ từ xa?"
    override val pushSuccessToast = "Đẩy mã nguồn thành công"
    override val pushErrorToast = "Đẩy mã nguồn thất bại"
    override val noConnectedPcTitle = "Chưa chọn máy tính đang kết nối"
    override val scanAndSelectPc = "Quét & Chọn máy tính"
    override val needsRepairBadge = "Cần ghép lại"
    override val authenticatedBadge = "Đã xác thực"
    override fun antigravityCliLabel(v: String) = "Antigravity CLI: $v"
    override fun tokenExpiryLabel(t: String) = "Token hết hạn: $t"
    override val unknownLabel = "Không rõ"
    override fun openAcpSessions(n: Int) = "Phiên đang mở ($n)"
    override val allPcsChip = "Tất cả máy"
    override val thisPcOnlyChip = "Chỉ máy này"
    override val noRunningAcpSessions = "Không có phiên nào đang chạy."
    override val defaultSessionTitle = "Phiên làm việc"
    override val closeSessionBtn = "Đóng phiên"
    override val modelQuotaTitle = "Hạn mức sử dụng"
    override val refreshUsageCd = "Cập nhật hạn mức"
    override val disabledLabel = "Tạm khóa"
    override fun resetLabel(t: String) = "Làm mới: $t"
    override val noUsageData = "Chưa có dữ liệu hạn mức."
    override val loadingUsageData = "Đang tải dữ liệu hạn mức..."
    override val hideRawUsage = "Ẩn chi tiết thô"
    override val showRawUsage = "Xem chi tiết thô"
    override fun availableModelsTitle(n: Int) = "Mô hình khả dụng ($n)"
    override val reloadModelsCd = "Tải lại danh sách mô hình"
    override val defaultBadge = "Mặc định"
    override val chatNowBtn = "Dùng ngay"
    override val settingsAppearance = "Giao diện"
    override val settingsLanguage = "Ngôn ngữ"
    override val langSystem = "Theo máy"
    override val langVi = "Tiếng Việt"
    override val langEn = "English"
    override val settingsUpdates = "Cập nhật ứng dụng"
    override fun currentVersionLabel(v: String, code: Int) = "Phiên bản hiện tại: v$v (bản $code)"
    override val updateManualHint = "Kiểm tra bản phát hành mới từ GitHub khi bạn bấm nút bên dưới."
    override val checkingUpdates = "Đang kiểm tra bản phát hành mới..."
    override val downloadAndInstallApk = "Tải & Cài đặt bản mới"
    override val viewOnGithub = "Xem trên GitHub"
    override fun downloadingApk(name: String, pct: String) = "Đang tải $name ($pct)"
    override fun needUnknownSourcesPerm(v: String) = "Đã tải xong v$v. Cần bật quyền cài đặt ứng dụng không xác định để cập nhật."
    override val grantPermAndInstall = "Cấp quyền & Cài đặt"
    override fun readyToInstallApk(v: String) = "Đã tải xong v$v và sẵn sàng cài đặt."
    override val openApkInstaller = "Mở trình cài đặt"
    override val checkForUpdatesBtn = "Kiểm tra cập nhật"
    override val githubReleasesBtn = "Trang phát hành"
    override val settingsDefaultMode = "Chế độ thực thi mặc định"
    override val settingsRules = "Quy tắc đính kèm"
    override val rulesDesc = "Các quy tắc đang bật sẽ tự động gửi kèm khi bạn nhắn tin."
    override val addPersonalRuleBtn = "Thêm quy tắc cá nhân"
    override val addRuleDialogTitle = "Thêm quy tắc"
    override val ruleTitleLabel = "Tên ngắn"
    override val rulePromptLabel = "Nội dung hướng dẫn gửi kèm"
    override val settingsNotifications = "Thông báo & Trải nghiệm"
    override val toggleBackgroundMonitor = "Giữ kết nối nền"
    override val toggleVibrateApproval = "Rung khi có yêu cầu phê duyệt"
    override val toggleSoundApproval = "Âm thanh thông báo phê duyệt"
    override val toggleVibrateComplete = "Rung nhẹ khi trả lời xong"
    override val toggleKeepScreenAwake = "Giữ sáng màn hình khi đang trả lời"
    override val settingsNetworkCode = "Mạng LAN & Hiển thị mã"
    override val toggleAutoScan = "Tự tìm máy tính khi mở ứng dụng"
    override val tcpPortsLabel = "Cổng TCP quét (cách nhau dấu phẩy)"
    override val savePortsAndScanBtn = "Lưu cổng & Quét lại"
    override val savedPortsToast = "Đã lưu cổng và bắt đầu quét"
    override fun codeFontSizeLabel(sp: Int) = "Cỡ chữ mã nguồn: $sp sp"
    override val settingsHostInfo = "Thông tin máy tính hiện tại"
    override fun manageProjectsOnPcBtn(n: Int) = "Quản lý dự án ($n)"
    override val noPcSelected = "Chưa chọn máy tính."
    override val qrTitle = "Quét mã QR từ máy tính"
    override val qrSubtitle = "Hướng camera vào mã QR trong ứng dụng Gravity Remote trên máy tính."
    override val qrNeedCamera = "Cần quyền Camera để quét mã QR ghép đôi nhanh."
    override val qrGrantCamera = "Cấp quyền Camera"
    override val themeSystem = "Theo hệ thống"
    override val themeLight = "Sáng"
    override val themeDark = "Tối"
    override val notifMonitorTitle = "Giám sát kết nối nền"
    override val notifMonitorDesc = "Duy trì kết nối với máy trạm đang mở phiên AI CLI"
    override val notifApprovalTitle = "Yêu cầu phê duyệt thao tác"
    override val notifApprovalDesc = "Cảnh báo ngay khi AI agent trên máy tính cần bạn phê duyệt"
    override val notifEventsTitle = "Hoàn tất tác vụ"
    override val notifEventsDesc = "Thông báo khi AI agent trả lời xong"
    override val notifWaitingPc = "Đang chạy nền chờ kết nối máy tính"
    override val notifPowerSaveSleep = "Chế độ tiết kiệm pin (đang chờ Push đánh thức)"
    override fun notifMonitoringSessions(n: Int) = "Đang giám sát $n phiên AI agent"
    override fun notifPendingAndOnline(pending: Int, online: Int) = "$pending yêu cầu chờ duyệt · $online phiên trực tuyến"
    override fun notifTurnCompleteTitle(pc: String) = "[$pc] Đã hoàn tất"
    override fun notifTurnCompleteBody(proj: String) = "$proj đã trả lời xong."
    override val errCannotConnectPc = "Không thể kết nối tới máy tính"
    override val errInvalidUrl = "URL không hợp lệ"
    override val errInvalidPcAddress = "Địa chỉ máy tính không hợp lệ"
    override val errInvalidPin = "PIN phải gồm đúng 6 chữ số"
    override val errNoPcSelected = "Chưa chọn máy tính"
    override val errPcNotFound = "Không tìm thấy máy tính"
    override val errTokenExpired = "Phiên xác thực đã hết hạn hoặc không hợp lệ"
    override fun errNoMacAddress(name: String) = "Chưa có địa chỉ MAC của $name. Hãy kết nối 1 lần khi máy bật để tự lưu."
    override fun errWolFailed(msg: String) = "Gửi tín hiệu đánh thức thất bại: $msg"
    override fun toastWolSent(name: String) = "Đã gửi tín hiệu đánh thức $name, đang chờ phản hồi..."
    override val errOpenConversation = "Không mở được cuộc trò chuyện từ máy tính"
    override fun errScanDesktopProjects(msg: String) = "Không quét được dự án từ máy tính: $msg"
    override val errOpenProject = "Không mở được dự án trên máy tính"
    override fun errFetchUsage(msg: String) = "Lỗi tải hạn mức: $msg"
    override fun errFetchModels(msg: String) = "Lỗi tải danh sách mô hình: $msg"
    override val toastDeviceRevoked = "Đã thu hồi quyền truy cập thiết bị"
    override fun errPatchSession(msg: String) = "Không đổi được cấu hình phiên: $msg"
    override fun errCreateSession(msg: String) = "Không tạo được cuộc trò chuyện: $msg"
    override val errSendApprovalWs = "Chưa gửi được phản hồi phê duyệt do mất kết nối"
    override val noticeAllowedOnce = "Đã cho phép thao tác này"
    override val noticeAllowedAlways = "Đã cho phép luôn trong phiên này"
    override val noticeDenied = "Đã từ chối thao tác"
    override fun attachedImagesLabel(n: Int) = "[$n ảnh đính kèm]"
    override val genericError = "Lỗi"
}

object EnStrings : AppStrings {
    override val isVietnamese = false
    override val appName = "Gravity Remote"
    override val viewChat = "Cockpit"
    override val viewPcs = "Computers & Connections"
    override val viewDiff = "Changes & Files"
    override val viewUsage = "Quota & Sessions"
    override val viewSettings = "Settings"
    override val backToChat = "Back to chat"
    override val approveBannerAction = "Review"
    override val syncingHistoryToast = "Syncing history from computer..."
    override val navigationMenuPane = "Navigation menu"
    override val tapToConnectPc = "Tap to connect a computer"
    override val openHistoryCd = "Open chat history"
    override val openDiffCd = "View changes and files"
    override val newChatCd = "New conversation"
    override val heroWelcomeNoPc = "AI Workstation Cockpit"
    override val heroSubtitleNoPc = "Claude Code · Codex · Antigravity — Scan the QR code on your PC for LAN / Iroh E2EE control."
    override val scanQr = "Scan QR"
    override val findPc = "Find computer"
    override val heroGreeting = "What should your rig run?"
    override val noProjectSelected = "No project selected"
    override val wakePc = "Wake computer"
    override val starterStatusLabel = "Summarize Git status"
    override val starterStatusPrompt = "Check git status, uncommitted changes, and summarize the current project state."
    override val starterTestLabel = "Run project tests"
    override val starterTestPrompt = "Run the current test suite and analyze any failures."
    override val starterReviewLabel = "Review current changes"
    override val starterReviewPrompt = "Review the current git diff, spot potential bugs, and suggest improvements."
    override val starterExplainLabel = "Explain project structure"
    override val starterExplainPrompt = "Briefly explain the main architecture of this project."
    override val composerPlaceholderNoPc = "Connect a computer to start chatting..."
    override val composerPlaceholder = "Task your AI agent..."
    override val attachToolsCd = "Attach and tools"
    override val voiceInputCd = "Voice input"
    override val voicePromptTitle = "Speak your request for AI agent"
    override val voiceNotSupported = "Voice input is not supported on this device"
    override val stopCd = "Stop"
    override val sendCd = "Send"
    override val removeImageCd = "Remove image"
    override val photoReadError = "Could not read selected photo"
    override val toolsSheetTitle = "Attachments & Tools"
    override val photoLibrary = "Photo library"
    override val takePhoto = "Take photo"
    override val insertFileRef = "Insert file (@)"
    override val slashCommands = "Commands (/)"
    override val projectTasks = "Project tasks"
    override val enabledMcpsPrefix = "Enabled MCPs: "
    override val contextPctSuffix = "% context"
    override val copiedToast = "Copied"
    override val copyCd = "Copy"
    override val copyCodeCd = "Copy code"
    override val scrollToBottom = "Scroll to bottom"
    override val waitingConnection = "Waiting for connection..."
    override val imageAttached = "Image attached"
    override val activityThinkingNow = "Thinking..."
    override val activityExecutingNow = "Executing..."
    override val activityThoughtDone = "Thought process"
    override fun activityDoneSteps(n: Int) = "Completed · $n steps"
    override val activitySheetTitle = "Execution details"
    override val activityThoughtSection = "Reasoning"
    override val activityStepDone = "Done"
    override val activityStepRunning = "Running"
    override val activityStepError = "Error"
    override val syncHistoryCd = "Sync history"
    override val toggleThemeCd = "Switch theme"
    override val newChatButton = "New chat"
    override val searchHistoryPlaceholder = "Search chats..."
    override val filterAll = "All"
    override val filterThisProject = "This project"
    override val filterThisPc = "This PC"
    override val groupByProject = "By project"
    override val groupByDate = "By date"
    override val emptyHistoryNoPc = "Connect a computer to sync conversations."
    override val emptyHistory = "No conversations yet."
    override val defaultConvTitle = "Conversation"
    override val freeLabel = "General"
    override val deleteConvCd = "Delete conversation"
    override val dateToday = "Today"
    override val dateYesterday = "Yesterday"
    override val dateLast7Days = "Last 7 days"
    override val dateOlder = "Older"
    override val navProjects = "Projects"
    override val navPcs = "Computers & Connections"
    override val navDiff = "Changes & Files"
    override val navUsage = "Quota & Sessions"
    override val navSettings = "Settings"
    override val pcNotConnectedHint = "Not connected · Scan QR"
    override val statusOnline = "Online"
    override val statusOffline = "Offline"
    override val originDesktop = "Desktop"
    override val originCli = "CLI"
    override val originMobile = "Mobile"
    override val approvalBadge = "Approval required"
    override val approvalDefaultTitle = "Approve action"
    override val hideDetail = "Hide details"
    override val showDetailJson = "Technical details"
    override val allowOnce = "Allow once"
    override val allowAlways = "Always allow"
    override val deny = "Deny"
    override val noLanSubnet = "No Wi-Fi LAN detected"
    override val addManualCd = "Add manually"
    override val scanWifiCd = "Scan Wi-Fi"
    override val scanningWifi = "Scanning Wi-Fi for computers..."
    override val noPcFoundTitle = "No computers found"
    override val noPcFoundBody = "Start Gravity Remote on your computer and stay on the same Wi-Fi (or enter a Tailscale address)."
    override val rescanWifi = "Scan Wi-Fi again"
    override fun pcProjectsCount(n: Int) = "$n projects"
    override fun pcPendingAlerts(n: Int) = "$n pending"
    override val pcNeedsRepair = "Scan QR to re-pair"
    override val openChatAction = "Open chat"
    override val selectPcAction = "Select this computer"
    override val changePinAction = "Re-pair QR"
    override val pairPinAction = "Pair with 6-digit PIN"
    override val manageProjectsAction = "Manage projects"
    override val pairedDevicesAction = "Paired devices"
    override val editAction = "Edit"
    override val deleteAction = "Remove computer"
    override val moreActionsCd = "More options"
    override fun pairedDevicesTitle(name: String) = "Paired devices · $name"
    override val noDevicesData = "No paired devices yet."
    override val revokeCd = "Revoke access"
    override val closeAction = "Close"
    override val invalidQrToast = "Invalid Gravity Remote QR code"
    override fun pairedPcToast(name: String) = "Paired $name"
    override fun qrPairFailedToast(msg: String) = "QR pairing failed: $msg"
    override fun pairDialogTitle(name: String) = "Pair with $name"
    override val pin6DigitsLabel = "6-digit PIN on computer"
    override val connectingLabel = "Connecting..."
    override val connectAction = "Connect"
    override val cancelAction = "Cancel"
    override val manualPcTitle = "Add computer manually"
    override val urlOrIpPortLabel = "URL or IP:Port"
    override val aliasOptionalLabel = "Display name (optional)"
    override val pin6ShortLabel = "6-digit PIN"
    override val pairingLabel = "Pairing..."
    override val pairAction = "Pair"
    override val editPcTitle = "Edit computer"
    override val displayNameLabel = "Display name"
    override val tailscaleUrlLabel = "Tailscale URL (100.x.y.z:8765)"
    override val pcIconLabel = "Computer icon"
    override val manageOrAddPcsAction = "Add / Manage computers"
    override val selectPcAccountHint = "Tap to select or pair a PC"
    override val repairPinBtn = "Re-pair QR"
    override val tokenSectionTitle = "Account & Connection Token"
    override val switchAccountCd = "Switch computer account"
    override val emptyHistoryForPc = "No conversations on this computer yet."
    override val saveAction = "Save"
    override val projectManagerTitle = "Manage Projects"
    override val projectManagerSub = "Add, edit, pin, or import workspaces from local AI CLIs"
    override val addAction = "Add"
    override val needOnlinePcForProjects = "Select an online computer to manage projects."
    override val searchProjectPlaceholder = "Search projects by name or path..."
    override fun projectsOnPc(name: String, n: Int) = "Projects on $name ($n)"
    override val noMatchingProjects = "No matching projects."
    override val pinnedBadge = "Pinned"
    override val pinProjectCd = "Pin project"
    override val editProjectCd = "Edit project"
    override val removeProjectCd = "Remove project"
    override fun openSessionsCount(n: Int) = "$n active"
    override val desktopWorkspacesTitle = "From Local AI CLIs"
    override val rescanDesktopCd = "Rescan"
    override val noExtraDesktopWorkspaces = "No additional unsynced workspaces found."
    override fun allDesktopWorkspacesSynced(n: Int) = "All $n AI CLI workspaces are synced."
    override fun convCountSuffix(n: Int) = "$n chats"
    override val importAction = "Import"
    override fun importedProjectToast(name: String) = "Imported $name"
    override val importProjectError = "Import failed"
    override fun addedProjectToast(name: String) = "Added $name"
    override fun updatedProjectToast(name: String) = "Updated $name"
    override fun removeProjectConfirmTitle(name: String) = "Remove project '$name'?"
    override fun removeProjectConfirmBody(name: String) = "This only removes the project from Gravity Remote on $name and keeps all files on disk."
    override val removeAction = "Remove"
    override fun removedProjectToast(name: String) = "Removed $name"
    override val removeProjectError = "Failed to remove project"
    override fun addProjectDialogTitle(name: String) = "Add project on $name"
    override val folderPathLabel = "Folder path on computer"
    override val createFolderIfMissing = "Create folder if missing"
    override val initGitRepo = "Initialize Git (git init)"
    override val savingLabel = "Saving..."
    override val addProjectAction = "Add project"
    override val editProjectDialogTitle = "Edit project"
    override val pcPathLabel = "Path on computer"
    override val defaultModeForProject = "Default mode for project"
    override val defaultModelForProject = "Default model for project"
    override val followGlobalDefault = "Use global default"
    override val quickSwitcherTitle = "Quick Switcher"
    override val quickSwitcherPlaceholder = "Search computers, projects, or chats..."
    override val desktopSection = "Computers"
    override val filteringAllPcs = "Showing: All"
    override val showAllPcs = "Show all"
    override fun projectsOnPcShort(name: String) = "Projects on $name"
    override val manageProjectsShort = "Manage"
    override fun conversationsCount(n: Int) = "Conversations ($n)"
    override val noMatchingConversations = "No matching conversations."
    override val runningBadge = "Running"
    override val notImportedBadge = "Not imported"
    override val sessionControlTitle = "Workspace & Model"
    override val pcSection = "Computer"
    override val projectSection = "Project"
    override val addEditProjectAction = "Manage projects"
    override val noProjectsOnDesktopHint = "No projects on this computer yet. Tap \"Manage projects\" to import or add one."
    override val modelSection = "AI Model"
    override val modeSection = "Execution mode"
    override val rulesSection = "Attached rules"
    override fun branchLabel(branch: String) = "Branch: $branch"
    override val wrapLinesCd = "Wrap lines"
    override val refreshCd = "Refresh"
    override fun tabChanges(n: Int) = "Changes ($n)"
    override fun tabFiles(n: Int) = "Files ($n)"
    override val gitStageAll = "Stage all"
    override val gitCommitBtn = "Commit..."
    override val gitPullBtn = "Pull"
    override val gitPushBtn = "Push..."
    override val pullDoneToast = "Pull completed"
    override val pullErrorToast = "Pull failed"
    override val allFilesChip = "All"
    override val loadingDiff = "Loading git diff..."
    override val noUncommittedChanges = "No uncommitted changes in this project."
    override val askAiAboutFile = "Ask AI"
    override fun askAiPromptForFile(path: String) = "Please review and explain @$path."
    override val searchFilesPlaceholder = "Search files in project..."
    override val cannotReadFileToast = "Cannot read file"
    override fun gitCommitTitle(name: String) = "Commit ($name)"
    override val commitMessageLabel = "Commit message"
    override val commitSuccessToast = "Commit succeeded"
    override val commitErrorToast = "Commit failed"
    override val gitPushConfirmTitle = "Confirm Git Push"
    override fun gitPushConfirmBody(name: String) = "Push current commits of $name to remote?"
    override val pushSuccessToast = "Push succeeded"
    override val pushErrorToast = "Push failed"
    override val noConnectedPcTitle = "No connected computer selected"
    override val scanAndSelectPc = "Scan & Select PC"
    override val needsRepairBadge = "Re-pair required"
    override val authenticatedBadge = "Authenticated"
    override fun antigravityCliLabel(v: String) = "Antigravity CLI: $v"
    override fun tokenExpiryLabel(t: String) = "Token expires: $t"
    override val unknownLabel = "Unknown"
    override fun openAcpSessions(n: Int) = "Active sessions ($n)"
    override val allPcsChip = "All PCs"
    override val thisPcOnlyChip = "This PC only"
    override val noRunningAcpSessions = "No active sessions running."
    override val defaultSessionTitle = "Session"
    override val closeSessionBtn = "Close"
    override val modelQuotaTitle = "Model Quota"
    override val refreshUsageCd = "Refresh usage"
    override val disabledLabel = "Disabled"
    override fun resetLabel(t: String) = "Resets: $t"
    override val noUsageData = "No quota data yet."
    override val loadingUsageData = "Loading quota data..."
    override val hideRawUsage = "Hide raw output"
    override val showRawUsage = "Show raw output"
    override fun availableModelsTitle(n: Int) = "Available models ($n)"
    override val reloadModelsCd = "Reload models"
    override val defaultBadge = "Default"
    override val chatNowBtn = "Use now"
    override val settingsAppearance = "Appearance"
    override val settingsLanguage = "Language"
    override val langSystem = "System"
    override val langVi = "Tiếng Việt"
    override val langEn = "English"
    override val settingsUpdates = "App updates"
    override fun currentVersionLabel(v: String, code: Int) = "Current version: v$v (build $code)"
    override val updateManualHint = "Check GitHub for new releases when you tap below."
    override val checkingUpdates = "Checking for updates..."
    override val downloadAndInstallApk = "Download & Install"
    override val viewOnGithub = "View on GitHub"
    override fun downloadingApk(name: String, pct: String) = "Downloading $name ($pct)"
    override fun needUnknownSourcesPerm(v: String) = "Downloaded v$v. Enable 'Install unknown apps' to continue."
    override val grantPermAndInstall = "Grant permission & Install"
    override fun readyToInstallApk(v: String) = "Downloaded v$v and ready to install."
    override val openApkInstaller = "Open installer"
    override val checkForUpdatesBtn = "Check for updates"
    override val githubReleasesBtn = "Releases"
    override val settingsDefaultMode = "Default execution mode"
    override val settingsRules = "Prompt rules"
    override val rulesDesc = "Enabled rules are automatically attached to your messages."
    override val addPersonalRuleBtn = "Add custom rule"
    override val addRuleDialogTitle = "Add rule"
    override val ruleTitleLabel = "Short name"
    override val rulePromptLabel = "Instruction text"
    override val settingsNotifications = "Notifications & Experience"
    override val toggleBackgroundMonitor = "Keep background monitor active"
    override val toggleVibrateApproval = "Vibrate on approval request"
    override val toggleSoundApproval = "Sound on approval request"
    override val toggleVibrateComplete = "Light vibration when reply finishes"
    override val toggleKeepScreenAwake = "Keep screen awake while replying"
    override val settingsNetworkCode = "LAN & Code display"
    override val toggleAutoScan = "Auto-scan for computers on launch"
    override val tcpPortsLabel = "TCP scan ports (comma-separated)"
    override val savePortsAndScanBtn = "Save ports & Rescan"
    override val savedPortsToast = "Ports saved and scan started"
    override fun codeFontSizeLabel(sp: Int) = "Code font size: $sp sp"
    override val settingsHostInfo = "Current computer info"
    override fun manageProjectsOnPcBtn(n: Int) = "Manage projects ($n)"
    override val noPcSelected = "No computer selected."
    override val qrTitle = "Scan QR code from computer"
    override val qrSubtitle = "Point your camera at the QR code in Gravity Remote Setup on your PC."
    override val qrNeedCamera = "Camera permission is needed to scan the pairing QR code."
    override val qrGrantCamera = "Grant camera permission"
    override val themeSystem = "System"
    override val themeLight = "Light"
    override val themeDark = "Dark"
    override val notifMonitorTitle = "Background connection monitor"
    override val notifMonitorDesc = "Keeps connected to workstations running AI CLI sessions"
    override val notifApprovalTitle = "Action approval requests"
    override val notifApprovalDesc = "Alerts immediately when an AI agent needs your approval"
    override val notifEventsTitle = "Task completed"
    override val notifEventsDesc = "Notifies when an AI agent finishes replying"
    override val notifWaitingPc = "Running in background waiting for a computer"
    override val notifPowerSaveSleep = "Battery saver active (waiting for push wakeup)"
    override fun notifMonitoringSessions(n: Int) = "Monitoring $n AI agent sessions"
    override fun notifPendingAndOnline(pending: Int, online: Int) = "$pending pending approvals · $online online"
    override fun notifTurnCompleteTitle(pc: String) = "[$pc] Completed"
    override fun notifTurnCompleteBody(proj: String) = "$proj finished replying."
    override val errCannotConnectPc = "Cannot connect to computer"
    override val errInvalidUrl = "Invalid URL"
    override val errInvalidPcAddress = "Invalid computer address"
    override val errInvalidPin = "PIN must be exactly 6 digits"
    override val errNoPcSelected = "No computer selected"
    override val errPcNotFound = "Computer not found"
    override val errTokenExpired = "Authentication token expired or invalid"
    override fun errNoMacAddress(name: String) = "No MAC address saved for $name. Connect once while awake to save it."
    override fun errWolFailed(msg: String) = "Wake-on-LAN failed: $msg"
    override fun toastWolSent(name: String) = "Wake signal sent to $name, waiting for response..."
    override val errOpenConversation = "Could not open conversation from computer"
    override fun errScanDesktopProjects(msg: String) = "Failed to scan desktop projects: $msg"
    override val errOpenProject = "Could not open project on computer"
    override fun errFetchUsage(msg: String) = "Failed to load quota: $msg"
    override fun errFetchModels(msg: String) = "Failed to load models: $msg"
    override val toastDeviceRevoked = "Device access revoked"
    override fun errPatchSession(msg: String) = "Failed to update session settings: $msg"
    override fun errCreateSession(msg: String) = "Failed to create conversation: $msg"
    override val errSendApprovalWs = "Could not send approval decision (disconnected)"
    override val noticeAllowedOnce = "Action allowed once"
    override val noticeAllowedAlways = "Always allowed for this session"
    override val noticeDenied = "Action denied"
    override fun attachedImagesLabel(n: Int) = "[$n attached image(s)]"
    override val genericError = "Error"
}

val LocalAppStrings = staticCompositionLocalOf<AppStrings> { ViStrings }

object GravityStrings {
    val current: AppStrings
        @Composable
        @ReadOnlyComposable
        get() = LocalAppStrings.current
}
