package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@Schema(description = "知识库增量同步结果")
public class RagSyncResponse {
    private int scanned;
    private int indexed;
    private int skipped;
    private int removed;
    private int chunkCount;
    private int embeddedChunks;
    private int reusedChunks;
    private String message;
}
