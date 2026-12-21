package com.medicare.ai.agent;

import com.medicare.dto.AiAgentStep;

import java.util.ArrayList;
import java.util.List;

/**
 * 动作步骤模板：计划卡片与执行回显使用同一套 key/标题，前端按 key 更新状态。
 */
public final class AgentStepFactory {

    private AgentStepFactory() {
    }

    public static List<AiAgentStep> pending(String actionId) {
        return build(actionId, "pending");
    }

    public static List<AiAgentStep> done(String actionId) {
        return build(actionId, "done");
    }

    private static List<AiAgentStep> build(String actionId, String status) {
        List<String> titles = switch (actionId == null ? "" : actionId) {
            case "medicine.stock.in" -> List.of("校验角色权限", "定位药品", "填写入库信息", "写入库存并记录流水", "校验入库结果");
            case "medicine.stock.out" -> List.of("校验角色权限", "定位药品", "填写出库信息", "扣减库存并记录流水", "校验出库结果");
            case "medicine.update" -> List.of("校验角色权限", "定位药品", "核对修改项", "保存药品档案", "校验修改结果");
            case "medicine.create" -> List.of("校验角色权限", "确认药品信息", "创建药品档案", "校验创建结果");
            case "medicine.create_and_stock_in" -> List.of("校验角色权限", "确认药品信息", "创建药品档案", "完成首次入库", "校验库存与流水");
            case "medicine.delete" -> List.of("校验角色权限", "定位药品", "删除药品档案", "校验删除结果");
            case "patient.create" -> List.of("校验角色权限", "核对患者信息", "创建患者档案", "校验创建结果");
            case "patient.update" -> List.of("校验角色权限", "定位患者", "核对修改项", "保存患者档案", "校验修改结果");
            case "prescription.dispense" -> List.of("校验角色权限", "定位处方", "核对处方并发药", "校验处方状态");
            case "prescription.return" -> List.of("校验角色权限", "定位处方", "退药并回补库存", "校验处方状态");
            case "prescription.cancel" -> List.of("校验角色权限", "定位处方", "作废处方", "校验处方状态");
            case "registration.call_next" -> List.of("校验角色权限", "读取候诊队列", "呼叫下一位患者", "刷新候诊状态");
            case "registration.complete" -> List.of("校验角色权限", "定位挂号记录", "完成接诊", "刷新挂号状态");
            case "registration.cancel" -> List.of("校验角色权限", "定位挂号记录", "退号并释放号源", "刷新挂号状态");
            default -> List.of("校验角色权限", "执行操作", "校验结果");
        };
        List<AiAgentStep> steps = new ArrayList<>();
        for (int i = 0; i < titles.size(); i++) {
            steps.add(AiAgentStep.builder()
                    .key("step" + (i + 1))
                    .title(titles.get(i))
                    .status(status)
                    .build());
        }
        return steps;
    }
}
