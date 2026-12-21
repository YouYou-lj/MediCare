package com.medicare.controller;

import com.medicare.annotation.RateLimit;
import com.medicare.clinical.spi.ClinicalActionPort;
import com.medicare.dto.*;
import com.medicare.exception.BusinessException;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.security.Role;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.service.AiAssistantService;
import com.medicare.service.AiAgentService;
import com.medicare.service.AiReminderService;
import com.medicare.service.AiChatHistoryService;
import com.medicare.ai.policy.AiAvailability;
import com.medicare.ai.policy.AiExternalPolicy;
import com.medicare.ai.rag.RagService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.file.Path;
import java.util.List;

/**
 * AI 助手控制器 —— 对话、RAG 检索、会话历史。
 * <p>
 * 所有接口要求登录；知识库重建仅超级管理员（DB 标志位 super_admin）。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "AI 助手", description = "AI 助手基础对话接口")
public class AiController {

    private final AiAssistantService aiAssistantService;
    private final AiReminderService aiReminderService;
    private final AiAgentService aiAgentService;
    private final ClinicalActionPort clinicalActionPort;
    private final RagService ragService;
    private final AiChatHistoryService aiChatHistoryService;
    private final CurrentUserProvider currentUserProvider;

    /*
     * 运行模式探针只需要 4 个只读配置值：用 @Value 直接读，避免给 @WebMvcTest 切片
     * （AuthorizationMatrixTest 等）新增必须 mock 的 Bean。降级判定复用 AiExternalPolicy
     * 的静态规则，保持与 service 层同一个真源。
     */
    @Value("${ai.external.enabled:false}")
    private boolean aiExternalEnabled;

    @Value("${ai.provider:}")
    private String aiProvider;

    @Value("${ai.model:}")
    private String aiModel;

    @Value("${ai.api-key:}")
    private String aiApiKey;

    /**
     * 运行模式探针：前端 AI 面板在发起对话前拉取，用于判断服务可用性。
     */
    @GetMapping("/status")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "AI 助手运行模式")
    public Result<AiStatusResponse> status() {
        String reason = AiExternalPolicy.degradedReason(aiExternalEnabled, aiApiKey);
        if (reason == null && !AiAvailability.isOpenAiCompatibleProvider(aiProvider)) {
            reason = "AI 服务未就绪：当前提供方不支持 OpenAI 兼容协议";
        }
        boolean degraded = reason != null;
        return Result.ok(AiStatusResponse.builder()
                .mode(degraded ? "local" : "external")
                .provider(aiProvider)
                .model(aiModel)
                .externalEnabled(aiExternalEnabled)
                .apiKeyConfigured(aiApiKey != null && !aiApiKey.isBlank())
                .reason(reason)
                .build());
    }

    /**
     * AI 操作：叫下一位候诊患者。
     * <p>只开放「叫号」这一低风险动作；前端必须弹出确认框，执行结果复用既有叫号服务并落审计。</p>
     */
    @PostMapping("/actions/call-next")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @RateLimit(limit = 10, window = 60, type = RateLimit.Type.USER, message = "叫号操作过于频繁，请稍后再试")
    @Operation(summary = "AI 操作：叫下一位候诊患者")
    public Result<AiActionResult> callNextPatient() {
        CurrentUser user = currentUserProvider.requireCurrent();
        Long doctorId = user.role() == Role.DOCTOR ? user.doctorId() : null;
        if (user.role() == Role.DOCTOR && doctorId == null) {
            throw new BusinessException(400, "当前医生账号未绑定医生档案，无法叫号");
        }
        Long targetId = clinicalActionPort.callNextWaiting(doctorId);
        if (targetId == null) {
            return Result.ok(AiActionResult.builder()
                    .action("CALL_NEXT")
                    .executed(false)
                    .message("当前没有候诊患者")
                    .route("/workstation")
                    .build());
        }
        return Result.ok(AiActionResult.builder()
                .action("CALL_NEXT")
                .executed(true)
                .targetId(targetId)
                .message("已叫号，请到医生工作站查看")
                .route("/workstation")
                .build());
    }

    /** 按当前角色返回工作提醒（聚合数字，不含患者身份信息）。 */
    @GetMapping("/reminders")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "AI 助手工作提醒")
    public Result<List<AiReminder>> reminders() {
        return Result.ok(aiReminderService.remindersFor(currentUserProvider.requireCurrent()));
    }

    /** 生成受控操作计划（当前支持药品入库）；无法识别时 data 为 null。 */
    @PostMapping("/agent/plan")
    @PreAuthorize("isAuthenticated()")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "AI 操作规划过于频繁，请稍后再试")
    @Operation(summary = "AI 生成受控操作计划")
    public Result<AiAgentPlan> planAgentTask(@Valid @RequestBody AiAgentPlanRequest request) {
        return Result.ok(aiAgentService.plan(request.getMessage(),
                currentUserProvider.requireCurrent(), request.getSessionId()).orElse(null));
    }

    /** 执行已确认的操作计划；visible/silent 只是交互方式，后端写路径相同。 */
    @PostMapping("/agent/execute")
    @PreAuthorize("isAuthenticated()")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "AI 操作执行过于频繁，请稍后再试")
    @Operation(summary = "AI 执行受控操作计划")
    public Result<AiAgentExecuteResponse> executeAgentTask(@Valid @RequestBody AiAgentExecuteRequest request) {
        return Result.ok(aiAgentService.execute(request.getPlanId(), request.getMode(),
                currentUserProvider.requireCurrent(), request.getSessionId(), request.getParams()));
    }

    /** 用户从相似药品候选中确认一个，转成可执行计划。 */
    @PostMapping("/agent/confirm-medicine")
    @PreAuthorize("isAuthenticated()")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "AI 操作确认过于频繁，请稍后再试")
    @Operation(summary = "确认 AI 规划中的药品候选")
    public Result<AiAgentPlan> confirmAgentMedicine(@Valid @RequestBody AiAgentConfirmRequest request) {
        return Result.ok(aiAgentService.confirmMedicine(request.getPlanId(), request.getMedicineId(),
                currentUserProvider.requireCurrent()));
    }

    /** 用户在 AI 候选选项中选择一个动作（或直接输入 actionId）后生成计划/查询结果。 */
    @PostMapping("/agent/choose")
    @PreAuthorize("isAuthenticated()")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "AI 操作确认过于频繁，请稍后再试")
    @Operation(summary = "AI 按候选动作生成计划/查询结果")
    public Result<AiAgentPlan> chooseAgentAction(@Valid @RequestBody AiAgentChooseRequest request) {
        return Result.ok(aiAgentService.choose(request.getActionId(), request.getParams(),
                request.getMessage(), request.getSessionId(), currentUserProvider.requireCurrent()));
    }

    @PostMapping("/chat")
    @RateLimit(limit = 20, window = 60, type = RateLimit.Type.USER, message = "AI 对话请求过于频繁，请稍后再试")
    @Operation(summary = "AI 助手基础对话")
    public Result<AiChatResponse> chat(@Valid @RequestBody AiChatRequest request) {
        return Result.ok(aiAssistantService.chat(request, currentUserProvider.requireCurrent()));
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(limit = 20, window = 60, type = RateLimit.Type.USER, message = "AI 流式对话请求过于频繁，请稍后再试")
    @Operation(summary = "AI 助手流式对话")
    public ResponseEntity<SseEmitter> streamChat(@Valid @RequestBody AiChatRequest request) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .cacheControl(CacheControl.noCache())
                .header("X-Accel-Buffering", "no")
                .body(aiAssistantService.streamChat(request, currentUser));
    }

    @PostMapping("/rag/sync")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    @RateLimit(limit = 30, window = 300, type = RateLimit.Type.USER, message = "知识库同步过于频繁，请稍后再试")
    @Operation(summary = "增量同步系统知识库文件")
    public Result<RagSyncResponse> syncRag() {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        return Result.ok(ragService.syncSystemFiles(resolveProjectRoot(), currentUser.id()));
    }

    @PostMapping("/rag/reindex")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    @RateLimit(limit = 5, window = 300, type = RateLimit.Type.USER, message = "知识库重建过于频繁，请稍后再试")
    @Operation(summary = "重建 RAG 文档知识库")
    public Result<RagReindexResponse> reindexRag() {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        return Result.ok(ragService.reindex(resolveProjectRoot(), currentUser.id()));
    }

    @PostMapping("/rag/query")
    @PreAuthorize("isAuthenticated()")
    @RateLimit(limit = 20, window = 60, type = RateLimit.Type.USER, message = "知识库问答请求过于频繁，请稍后再试")
    @Operation(summary = "RAG 文档知识库问答")
    public Result<AiChatResponse> queryRag(@Valid @RequestBody RagQueryRequest request) {
        return Result.ok(ragService.query(request));
    }

    @GetMapping("/chat/sessions")
    @Operation(summary = "分页获取当前用户 AI 会话列表（更新时间倒序）")
    public Result<PageResponse<ChatSessionResponse>> listSessions(
            @Parameter(description = "页码，从 0 开始") @RequestParam(value = "page", required = false) Integer page,
            @Parameter(description = "每页条数，默认 20，最大 100") @RequestParam(value = "size", required = false) Integer size) {
        return Result.ok(aiChatHistoryService.listSessions(
                currentUserProvider.requireCurrent().id(), PageQuery.of(page, size)));
    }

    @GetMapping("/chat/sessions/{id}/messages")
    @Operation(summary = "分页获取指定会话的历史消息（创建时间正序）")
    public Result<PageResponse<ChatMessageResponse>> listMessages(
            @PathVariable("id") Long sessionId,
            @Parameter(description = "页码，从 0 开始") @RequestParam(value = "page", required = false) Integer page,
            @Parameter(description = "每页条数，默认 20，最大 100") @RequestParam(value = "size", required = false) Integer size) {
        return Result.ok(aiChatHistoryService.listMessages(
                sessionId, currentUserProvider.requireCurrent().id(), PageQuery.of(page, size)));
    }

    @DeleteMapping("/chat/sessions")
    @Operation(summary = "批量删除当前用户的 AI 会话")
    public Result<Integer> deleteSessions(@Valid @RequestBody AiChatSessionBatchDeleteRequest request) {
        return Result.ok(aiChatHistoryService.deleteSessions(request.getIds(),
                currentUserProvider.requireCurrent().id()));
    }

    @DeleteMapping("/chat/sessions/{id}")
    @Operation(summary = "删除指定 AI 会话")
    public Result<Void> deleteSession(@PathVariable("id") Long sessionId) {
        aiChatHistoryService.deleteSession(sessionId, currentUserProvider.requireCurrent().id());
        return Result.ok();
    }

    @GetMapping("/entity-index/status")
    @Operation(summary = "AI 业务实体向量索引状态")
    public Result<java.util.Map<String, Object>> entityIndexStatus() {
        return Result.ok(aiAgentService.entityIndexStatus());
    }

    private Path resolveProjectRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        if (current.getFileName() != null && "medicare-server".equals(current.getFileName().toString())) {
            Path parent = current.getParent();
            return parent == null ? current : parent;
        }
        if (current.resolve("medicare-server").toFile().exists()) {
            return current;
        }
        Path parent = current.getParent();
        return parent == null ? current : parent;
    }
}
