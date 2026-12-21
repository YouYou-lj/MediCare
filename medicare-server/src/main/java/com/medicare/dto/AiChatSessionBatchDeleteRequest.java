package com.medicare.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 批量删除 AI 历史会话（只允许删除当前用户自己的会话）。 */
@Data
public class AiChatSessionBatchDeleteRequest {

    @NotEmpty(message = "请选择要删除的会话")
    @Size(max = 100, message = "一次最多删除 100 条会话")
    private List<Long> ids;
}
