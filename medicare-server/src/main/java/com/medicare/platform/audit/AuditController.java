package com.medicare.platform.audit;

import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 审计查询 API（只读）。
 * <p>
 * 权限：ADMIN 与 SUPER_ADMIN（SUPER_ADMIN 由 DB 标志位派生，与现有写法一致）。
 * <b>只提供 GET</b>：不提供任何 update/delete 端点，审计事件只能由 {@link AuditRecorder} 追加。
 * <p>
 * 分页：与其他集合接口统一为 {@code PageResponse}（page 0-based、size 默认 20 上限 100，
 * 归一化在 {@link PageQuery} 里完成）；超出上限夹到 100，不返回 400。
 */
@RestController
@RequestMapping("/api/audit/events")
@RequiredArgsConstructor
@Tag(name = "审计查询", description = "审计事件只读查询（ADMIN/SUPER_ADMIN）")
public class AuditController {

    private final AuditQueryService auditQueryService;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "查询审计事件（只读，默认最近 7 天）")
    public Result<PageResponse<AuditEventView>> events(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        LocalDateTime effectiveFrom = from != null ? from : LocalDateTime.now().minusDays(7);
        return Result.ok(auditQueryService.query(effectiveFrom, to, action, actorUserId, outcome,
                PageQuery.of(page, size)));
    }
}
