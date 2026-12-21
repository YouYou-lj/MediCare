package com.medicare.ai.agent;

import com.medicare.clinical.spi.ClinicalActionPort;
import com.medicare.clinical.spi.ClinicalQueryPort;
import com.medicare.clinical.spi.PatientDraft;
import com.medicare.clinical.spi.PatientOperationPort;
import com.medicare.clinical.spi.PatientView;
import com.medicare.clinical.spi.PrescriptionOperationPort;
import com.medicare.clinical.spi.PrescriptionView;
import com.medicare.clinical.spi.RegistrationOperationPort;
import com.medicare.clinical.spi.RegistrationView;
import com.medicare.dto.AiAgentExecuteResponse;
import com.medicare.dto.AiAgentResult;
import com.medicare.dto.AiAgentSuggestion;
import com.medicare.dto.DashboardStats;
import com.medicare.exception.BusinessException;
import com.medicare.identity.spi.UserSearchPort;
import com.medicare.identity.spi.UserSummary;
import com.medicare.masterdata.spi.MasterDataQueryPort;
import com.medicare.pharmacy.spi.InventoryLogView;
import com.medicare.pharmacy.spi.MedicineDraft;
import com.medicare.pharmacy.spi.MedicineOperationPort;
import com.medicare.pharmacy.spi.MedicinePatch;
import com.medicare.pharmacy.spi.MedicineStockPort;
import com.medicare.pharmacy.spi.MedicineView;
import com.medicare.platform.security.CurrentUser;
import com.medicare.service.DashboardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 动作执行器：所有 AI 写操作最终落到既有领域服务/SPI，不直接拼 SQL、不提供通用写接口。
 *
 * <p>查询动作返回结构化结果卡片（不入库）；写操作返回执行结果与审计链路一致的成功文案。
 * 执行前会再次校验角色和参数，前端表单回传的值不被信任。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentActionExecutor {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final MedicineOperationPort medicineOperationPort;
    private final MedicineStockPort medicineStockPort;
    private final PatientOperationPort patientOperationPort;
    private final PrescriptionOperationPort prescriptionOperationPort;
    private final RegistrationOperationPort registrationOperationPort;
    private final ClinicalQueryPort clinicalQueryPort;
    private final ClinicalActionPort clinicalActionPort;
    private final MasterDataQueryPort masterDataQueryPort;
    private final UserSearchPort userSearchPort;
    private final DashboardService dashboardService;
    private final ActionCatalog actionCatalog;

    // ------------------------------------------------------------------ 写操作

    public AiAgentExecuteResponse execute(ActionDefinition action, Map<String, Object> params,
                                          String mode, CurrentUser user) {
        if (!actionCatalog.allowed(action, user)) {
            throw new BusinessException(403, "当前角色没有该操作权限");
        }
        return switch (action.id()) {
            case "medicine.stock.in" -> executeStockIn(params, mode, user);
            case "medicine.stock.out" -> executeStockOut(params, mode, user);
            case "medicine.create" -> executeMedicineCreate(params, mode);
            case "medicine.create_and_stock_in" -> executeMedicineCreateAndStockIn(params, mode, user);
            case "medicine.update" -> executeMedicineUpdate(params, mode);
            case "medicine.delete" -> executeMedicineDelete(params, mode);
            case "patient.create" -> executePatientCreate(params, mode);
            case "patient.update" -> executePatientUpdate(params, mode);
            case "prescription.dispense" -> executePrescription(params, mode, "dispense");
            case "prescription.return" -> executePrescription(params, mode, "return");
            case "prescription.cancel" -> executePrescription(params, mode, "cancel");
            case "registration.call_next" -> executeCallNext(mode, user);
            case "registration.complete" -> executeRegistration(params, mode, "complete");
            case "registration.cancel" -> executeRegistration(params, mode, "cancel");
            default -> throw new BusinessException(422, "该操作暂未接入 AI 执行：" + action.title());
        };
    }

    private AiAgentExecuteResponse executeStockIn(Map<String, Object> params, String mode, CurrentUser user) {
        MedicineView medicine = requireMedicine(params);
        int quantity = requirePositiveInt(params, "quantity", "入库数量");
        String unit = string(params, "unit", medicine.unit() == null ? "盒" : medicine.unit());
        int before = medicine.stock() == null ? 0 : medicine.stock();
        int after = medicineStockPort.stockIn(medicine.id(), quantity, user.username(),
                "AI助手入库（" + ("silent".equals(mode) ? "隐式" : "显示") + "）");
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已完成：「" + medicine.name() + "」入库 " + quantity + " " + unit
                        + "，库存 " + before + " → " + after)
                .stockBefore(before)
                .stockAfter(after)
                .steps(AgentStepFactory.done("medicine.stock.in"))
                .build();
    }

    private AiAgentExecuteResponse executeStockOut(Map<String, Object> params, String mode, CurrentUser user) {
        MedicineView medicine = requireMedicine(params);
        int quantity = requirePositiveInt(params, "quantity", "出库数量");
        String unit = string(params, "unit", medicine.unit() == null ? "盒" : medicine.unit());
        int before = medicine.stock() == null ? 0 : medicine.stock();
        int after = medicineStockPort.stockOut(medicine.id(), quantity, user.username(),
                "AI助手出库（" + ("silent".equals(mode) ? "隐式" : "显示") + "）");
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已完成：「" + medicine.name() + "」出库 " + quantity + " " + unit
                        + "，库存 " + before + " → " + after)
                .stockBefore(before)
                .stockAfter(after)
                .steps(AgentStepFactory.done("medicine.stock.out"))
                .build();
    }

    private AiAgentExecuteResponse executeMedicineCreate(Map<String, Object> params, String mode) {
        String name = string(params, "name", "");
        if (name.isBlank()) {
            throw new BusinessException(422, "药品名称不能为空");
        }
        MedicineDraft draft = new MedicineDraft(
                name,
                nullableString(params, "spec"),
                nullableString(params, "unit"),
                integer(params, "safetyStock"),
                decimal(params, "price"),
                nullableString(params, "pinyinCode"),
                nullableString(params, "manufacturer"));
        MedicineView created = medicineOperationPort.create(draft);
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已新增药品「" + created.name() + "」"
                        + (created.spec() == null ? "" : "，规格 " + created.spec())
                        + "。如需入库请继续发起入库操作。")
                .steps(AgentStepFactory.done("medicine.create"))
                .result(medicineRows(List.of(created), "新增药品"))
                .build();
    }

    private AiAgentExecuteResponse executeMedicineCreateAndStockIn(Map<String, Object> params, String mode, CurrentUser user) {
        String name = string(params, "name", "");
        if (name.isBlank()) {
            throw new BusinessException(422, "药品名称不能为空");
        }
        int quantity = requirePositiveInt(params, "quantity", "入库数量");
        String unit = string(params, "unit", "盒");
        MedicineView created = medicineOperationPort.createAndStockIn(new MedicineDraft(
                name,
                nullableString(params, "spec"),
                unit,
                integer(params, "safetyStock"),
                decimal(params, "price"),
                null,
                nullableString(params, "manufacturer")), quantity, user.username(),
                "AI助手新增药品并入库（" + ("silent".equals(mode) ? "隐式" : "显示") + "）");
        int after = created.stock() == null ? quantity : created.stock();
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已完成：新增药品「" + created.name() + "」并入库 " + quantity + " " + unit
                        + "，当前库存 " + after)
                .stockBefore(0)
                .stockAfter(after)
                .steps(AgentStepFactory.done("medicine.create_and_stock_in"))
                .result(medicineRows(List.of(created), "新增结果"))
                .build();
    }

    private AiAgentExecuteResponse executeMedicineUpdate(Map<String, Object> params, String mode) {        MedicineView medicine = requireMedicine(params);
        MedicinePatch patch = new MedicinePatch(
                null,
                nullableString(params, "spec"),
                nullableString(params, "unit"),
                integer(params, "safetyStock"),
                decimal(params, "price"),
                nullableString(params, "pinyinCode"),
                nullableString(params, "manufacturer"),
                integer(params, "status"));
        if (patch.spec() == null && patch.unit() == null && patch.safetyStock() == null
                && patch.price() == null && patch.pinyinCode() == null
                && patch.manufacturer() == null && patch.status() == null) {
            throw new BusinessException(422, "没有识别到需要修改的字段（可修改规格/单位/零售价/安全库存/拼音码/厂家/状态）");
        }
        MedicineView updated = medicineOperationPort.update(medicine.id(), patch);
        List<String> changes = new ArrayList<>();
        addChange(changes, "规格", medicine.spec(), updated.spec());
        addChange(changes, "单位", medicine.unit(), updated.unit());
        addChange(changes, "零售价", medicine.price(), updated.price());
        addChange(changes, "安全库存", medicine.safetyStock(), updated.safetyStock());
        addChange(changes, "拼音码", medicine.pinyinCode(), updated.pinyinCode());
        addChange(changes, "厂家", medicine.manufacturer(), updated.manufacturer());
        addChange(changes, "状态", medicine.status(), updated.status());
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已修改「" + updated.name() + "」：" + String.join("；", changes))
                .steps(AgentStepFactory.done("medicine.update"))
                .result(medicineRows(List.of(updated), "修改结果"))
                .build();
    }

    private AiAgentExecuteResponse executeMedicineDelete(Map<String, Object> params, String mode) {
        MedicineView medicine = requireMedicine(params);
        medicineOperationPort.delete(medicine.id());
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已删除药品「" + medicine.name() + "」。")
                .steps(AgentStepFactory.done("medicine.delete"))
                .build();
    }

    private AiAgentExecuteResponse executePatientCreate(Map<String, Object> params, String mode) {
        PatientDraft draft = new PatientDraft(
                string(params, "name", ""),
                nullableString(params, "idCard"),
                integer(params, "gender"),
                date(params, "birthDate"),
                nullableString(params, "phone"),
                nullableString(params, "address"),
                nullableString(params, "allergyInfo"));
        PatientView created = patientOperationPort.create(draft);
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已为患者「" + created.name() + "」建档，患者编号 " + created.code() + "。")
                .steps(AgentStepFactory.done("patient.create"))
                .result(patientRows(List.of(created), "新增患者"))
                .build();
    }

    private AiAgentExecuteResponse executePatientUpdate(Map<String, Object> params, String mode) {
        PatientView patient = requirePatient(params);
        PatientDraft patch = new PatientDraft(
                null,
                null,
                integer(params, "gender"),
                date(params, "birthDate"),
                nullableString(params, "phone"),
                nullableString(params, "address"),
                nullableString(params, "allergyInfo"));
        if (patch.gender() == null && patch.birthDate() == null && patch.phone() == null
                && patch.address() == null && patch.allergyInfo() == null) {
            throw new BusinessException(422, "没有识别到需要修改的字段（可修改手机号/地址/过敏史/出生日期/性别）");
        }
        PatientView updated = patientOperationPort.update(patient.id(), patch);
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message("已更新患者「" + updated.name() + "」的档案。")
                .steps(AgentStepFactory.done("patient.update"))
                .result(patientRows(List.of(updated), "修改结果"))
                .build();
    }

    private AiAgentExecuteResponse executePrescription(Map<String, Object> params, String mode, String operation) {
        Long id = requireId(params, "prescriptionId", "处方 id");
        PrescriptionView prescription = prescriptionOperationPort.findById(id);
        if (prescription == null) {
            throw new BusinessException(404, "处方不存在：#" + id);
        }
        String message;
        switch (operation) {
            case "dispense" -> {
                prescriptionOperationPort.dispense(id);
                message = "已完成：处方 #" + id + " 已发药。";
            }
            case "return" -> {
                prescriptionOperationPort.returnPrescription(id);
                message = "已完成：处方 #" + id + " 已退药并回补库存。";
            }
            default -> {
                prescriptionOperationPort.cancel(id);
                message = "已完成：处方 #" + id + " 已作废。";
            }
        }
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message(message + "患者：" + safe(prescription.patientName()))
                .steps(AgentStepFactory.done("prescription." + operation))
                .build();
    }

    private AiAgentExecuteResponse executeCallNext(String mode, CurrentUser user) {
        Long doctorId = user.role() == com.medicare.platform.security.Role.DOCTOR ? user.doctorId() : null;
        Long registrationId = clinicalActionPort.callNextWaiting(doctorId);
        String message = registrationId == null
                ? "当前没有可呼叫的候诊患者。"
                : "已完成：已叫号，候诊记录 #" + registrationId + " 进入就诊中。";
        return AiAgentExecuteResponse.builder()
                .executed(registrationId != null)
                .mode(mode)
                .message(message)
                .steps(AgentStepFactory.done("registration.call_next"))
                .build();
    }

    private AiAgentExecuteResponse executeRegistration(Map<String, Object> params, String mode, String operation) {
        Long id = requireId(params, "registrationId", "挂号 id");
        RegistrationView registration = registrationOperationPort.findById(id);
        if (registration == null) {
            throw new BusinessException(404, "挂号记录不存在：#" + id);
        }
        if ("complete".equals(operation)) {
            registrationOperationPort.complete(id);
        } else {
            registrationOperationPort.cancel(id);
        }
        return AiAgentExecuteResponse.builder()
                .executed(true)
                .mode(mode)
                .message(("complete".equals(operation) ? "已完成：挂号 #" : "已完成：退号 #") + id
                        + "，患者：" + safe(registration.patientName()) + "。")
                .steps(AgentStepFactory.done("registration." + operation))
                .build();
    }

    // ------------------------------------------------------------------ 查询

    public QueryOutcome query(ActionDefinition action, Map<String, Object> params, CurrentUser user) {
        if (!actionCatalog.allowed(action, user)) {
            throw new BusinessException(403, "当前角色没有该查询权限");
        }
        return switch (action.id()) {
            case "medicine.query" -> queryMedicine(params);
            case "medicine.low_stock" -> queryLowStock(params);
            case "medicine.inventory_logs" -> queryInventoryLogs(params);
            case "patient.query" -> queryPatients(params);
            case "prescription.query" -> queryPrescriptions(params);
            case "registration.query" -> queryRegistrations(params);
            case "medical_record.query" -> queryRecords(params);
            case "schedule.query" -> querySchedules(params);
            case "department.query" -> queryDepartments(params);
            case "doctor.query" -> queryDoctors(params);
            case "dashboard.stats" -> queryDashboard();
            case "user.query" -> queryUsers(params);
            case "system.capabilities" -> queryCapabilities(user);
            case "system.navigate" -> queryNavigate(params, user);
            default -> throw new BusinessException(422, "该查询暂未接入 AI：" + action.title());
        };
    }

    private QueryOutcome queryMedicine(Map<String, Object> params) {
        String name = string(params, "medicineName", "");
        String spec = nullableString(params, "spec");
        if (name.isBlank()) {
            List<MedicineView> all = medicineOperationPort.listActive();
            return new QueryOutcome(medicineRows(all, "全部药品（" + all.size() + " 种）"), null, null, null);
        }
        List<MedicineView> matched = medicineOperationPort.listActive().stream()
                .filter(medicine -> sameName(medicine.name(), name))
                .toList();
        if (matched.isEmpty()) {
            AiAgentResult result = AiAgentResult.builder()
                    .found(false)
                    .title("未找到药品")
                    .message("没有找到药品「" + name + "」。需要我帮你新增该药品吗？")
                    .route("/pharmacy")
                    .build();
            Map<String, Object> suggestionParams = new LinkedHashMap<>();
            suggestionParams.put("name", name);
            if (spec != null) {
                suggestionParams.put("spec", spec);
            }
            return new QueryOutcome(result,
                    AiAgentSuggestion.builder()
                            .actionId("medicine.create")
                            .label("新增该药品")
                            .message("需要新增该药品")
                            .params(suggestionParams)
                            .build(),
                    "medicine.create", suggestionParams);
        }
        if (spec != null && !spec.isBlank()) {
            Optional<MedicineView> exact = matched.stream()
                    .filter(medicine -> sameSpec(medicine.spec(), spec))
                    .findFirst();
            if (exact.isEmpty()) {
                String existingSpecs = matched.stream()
                        .map(MedicineView::spec)
                        .filter(Objects::nonNull)
                        .filter(value -> !value.isBlank())
                        .distinct()
                        .reduce((left, right) -> left + "、" + right)
                        .orElse("无规格");
                Map<String, Object> suggestionParams = new LinkedHashMap<>();
                String suggestionAction;
                String label;
                if (matched.size() == 1 && (matched.get(0).spec() == null || matched.get(0).spec().isBlank())) {
                    suggestionParams.put("medicineId", matched.get(0).id());
                    suggestionParams.put("medicineName", matched.get(0).name());
                    suggestionParams.put("spec", spec);
                    suggestionAction = "medicine.update";
                    label = "补充该规格";
                } else {
                    suggestionParams.put("name", matched.get(0).name());
                    suggestionParams.put("spec", spec);
                    suggestionAction = "medicine.create";
                    label = "新增该规格";
                }
                AiAgentResult result = AiAgentResult.builder()
                        .found(false)
                        .title("未找到该规格")
                        .message("「" + matched.get(0).name() + "」当前没有规格 " + spec
                                + "（现有规格：" + existingSpecs + "）。需要我帮你" + label + "吗？")
                        .route("/pharmacy")
                        .build();
                return new QueryOutcome(result,
                        AiAgentSuggestion.builder()
                                .actionId(suggestionAction)
                                .label(label)
                                .message("需要" + label)
                                .params(suggestionParams)
                                .build(),
                        suggestionAction, suggestionParams);
            }
            return new QueryOutcome(medicineRows(List.of(exact.get()), "药品查询结果"), null, null, null);
        }
        return new QueryOutcome(medicineRows(matched, "药品查询结果"), null, null, null);
    }

    private QueryOutcome queryLowStock(Map<String, Object> params) {
        int limit = Math.min(positiveInt(params, "limit", 10), 50);
        List<MedicineView> low = medicineOperationPort.listActive().stream()
                .filter(medicine -> medicine.stock() != null && medicine.safetyStock() != null
                        && medicine.stock() <= medicine.safetyStock())
                .limit(limit)
                .toList();
        if (low.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(true).title("库存预警").message("当前没有低库存药品。").route("/pharmacy").build(),
                    null, null, null);
        }
        return new QueryOutcome(medicineRows(low, "低库存药品（" + low.size() + " 条）"), null, null, null);
    }

    private QueryOutcome queryInventoryLogs(Map<String, Object> params) {
        int limit = Math.min(positiveInt(params, "limit", 10), 50);
        String medicineName = nullableString(params, "medicineName");
        Long medicineId = null;
        String title = "最近库存流水";
        if (medicineName != null) {
            MedicineView medicine = findMedicineByName(medicineName).orElse(null);
            if (medicine == null) {
                return new QueryOutcome(AiAgentResult.builder()
                        .found(false).title("未找到药品")
                        .message("没有找到药品「" + medicineName + "」，无法查询流水。")
                        .route("/pharmacy").build(), null, null, null);
            }
            medicineId = medicine.id();
            title = "「" + medicine.name() + "」库存流水";
        }
        List<InventoryLogView> logs = medicineOperationPort.recentLogs(medicineId, limit);
        List<String> columns = List.of("入库时间", "类型", "数量", "批号", "有效期", "操作人", "备注", "药品");
        List<List<String>> rows = logs.stream()
                .map(log -> List.of(
                        format(log.logTime()),
                        logType(log.type()),
                        format(log.quantity()),
                        safe(log.batchNo()),
                        format(log.expiryDate()),
                        safe(log.operator()),
                        safe(log.remark()),
                        safe(log.medicineName())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(!logs.isEmpty())
                .title(title)
                .message(logs.isEmpty() ? "暂无库存流水。" : "共 " + logs.size() + " 条流水。")
                .columns(columns)
                .rows(rows)
                .route("/pharmacy")
                .build(), null, null, null);
    }

    private QueryOutcome queryPatients(Map<String, Object> params) {
        String keyword = string(params, "keyword", "");
        if (keyword.isBlank()) {
            List<PatientView> recent = patientOperationPort.listRecent(20);
            if (recent.isEmpty()) {
                return new QueryOutcome(AiAgentResult.builder()
                        .found(false).title("暂无患者")
                        .message("当前还没有患者档案。").route("/patients").build(), null, null, null);
            }
            return new QueryOutcome(patientRows(recent, "最近患者（" + recent.size() + " 位）"), null, null, null);
        }
        List<PatientView> patients = patientOperationPort.search(keyword, 10);
        if (patients.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到患者")
                    .message("没有找到与「" + keyword + "」匹配的患者。")
                    .route("/patients").build(), null, null, null);
        }
        return new QueryOutcome(patientRows(patients, "患者查询结果"), null, null, null);
    }

    private QueryOutcome queryPrescriptions(Map<String, Object> params) {
        Long id = longValue(params, "prescriptionId");
        String patientName = nullableString(params, "patientName");
        Boolean today = bool(params, "today");
        boolean listAll = id == null && (patientName == null || patientName.isBlank());
        List<PrescriptionView> prescriptions;
        if (id != null) {
            PrescriptionView view = prescriptionOperationPort.findById(id);
            prescriptions = view == null ? List.of() : List.of(view);
        } else {
            prescriptions = prescriptionOperationPort.search(patientName, today, listAll ? 20 : 10);
        }
        if (prescriptions.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到处方")
                    .message("没有找到匹配的处方。")
                    .route("/prescriptions").build(), null, null, null);
        }
        List<String> columns = List.of("处方 id", "处方号", "患者", "医生", "金额", "状态", "开方时间");
        List<List<String>> rows = prescriptions.stream()
                .map(item -> List.of(
                        format(item.id()), safe(item.code()), safe(item.patientName()), safe(item.doctorName()),
                        item.totalAmount() == null ? "-" : "¥" + item.totalAmount(),
                        safe(item.statusText()), format(item.createTime())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title(listAll ? "最近处方" : "处方查询结果").message("共 " + rows.size() + " 张处方。")
                .columns(columns).rows(rows).route("/prescriptions").build(), null, null, null);
    }

    private QueryOutcome queryNavigate(Map<String, Object> params, CurrentUser user) {
        String route = string(params, "route", "");
        AiPages.Page page = AiPages.byRoute(route).orElse(null);
        if (page == null) {
            return QueryOutcome.clarify("请告诉我要打开的页面名称，例如「处方管理」。");
        }
        if (!AiPages.canAccess(page, user)) {
            throw new BusinessException(403, "当前角色（" + ActionCatalog.roleLabel(user.roleValue())
                    + "）无权访问「" + page.title() + "」页面。");
        }
        AiAgentResult result = AiAgentResult.builder()
                .found(true).title("页面跳转").message("正在为您打开「" + page.title() + "」页面。")
                .route(page.route()).build();
        return new QueryOutcome(result, null, null, null);
    }

    private QueryOutcome queryRegistrations(Map<String, Object> params) {
        LocalDate date = date(params, "date");
        String patientName = nullableString(params, "patientName");
        Integer status = integer(params, "status");
        List<RegistrationView> registrations = registrationOperationPort.search(
                date == null ? LocalDate.now() : date, patientName, status, 10);
        if (registrations.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到挂号记录")
                    .message("没有找到匹配的挂号记录。")
                    .route("/registration").build(), null, null, null);
        }
        List<String> columns = List.of("挂号 id", "挂号号", "患者", "医生", "科室", "时段", "号序", "状态", "挂号时间");
        List<List<String>> rows = registrations.stream()
                .map(item -> List.of(
                        format(item.id()), safe(item.code()), safe(item.patientName()), safe(item.doctorName()),
                        safe(item.departmentName()), safe(item.timeSlot()), format(item.seqNo()),
                        safe(item.statusText()), format(item.regTime())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("挂号查询结果").message("共 " + rows.size() + " 条挂号记录。")
                .columns(columns).rows(rows).route("/registration").build(), null, null, null);
    }

    private QueryOutcome queryRecords(Map<String, Object> params) {
        String keyword = nullableString(params, "keyword");
        Long recordId = longValue(params, "recordId");
        List<ClinicalQueryPort.RecordView> records;
        if (recordId != null) {
            records = clinicalQueryPort.searchRecords("", 50).stream()
                    .filter(item -> recordId.equals(item.id())).limit(1).toList();
        } else {
            records = clinicalQueryPort.searchRecords(keyword == null ? "" : keyword, 10);
        }
        if (records.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到病历")
                    .message("没有找到匹配的病历。")
                    .route("/medical-records").build(), null, null, null);
        }
        List<String> columns = List.of("病历 id", "病历号", "患者", "医生", "主诉", "诊断", "创建时间");
        List<List<String>> rows = records.stream()
                .map(item -> List.of(
                        format(item.id()), safe(item.code()), safe(item.patientName()), safe(item.doctorName()),
                        safe(item.chiefComplaint()), safe(item.diagnosis()), format(item.createTime())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("病历查询结果").message("共 " + rows.size() + " 份病历。")
                .columns(columns).rows(rows).route("/medical-records").build(), null, null, null);
    }

    private QueryOutcome querySchedules(Map<String, Object> params) {
        LocalDate date = date(params, "date");
        String departmentName = nullableString(params, "departmentName");
        List<ClinicalQueryPort.ScheduleView> schedules =
                clinicalQueryPort.searchSchedules(date, departmentName, 10);
        if (schedules.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到排班")
                    .message("没有找到匹配的排班号源。")
                    .route("/registration").build(), null, null, null);
        }
        List<String> columns = List.of("排班 id", "排班号", "医生", "科室", "日期", "时段", "总号源", "剩余号源");
        List<List<String>> rows = schedules.stream()
                .map(item -> List.of(
                        format(item.id()), safe(item.code()), safe(item.doctorName()), safe(item.departmentName()),
                        format(item.workDate()), safe(item.timeSlot()), format(item.totalSlots()),
                        format(item.remainSlots())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("排班号源查询结果").message("共 " + rows.size() + " 条排班。")
                .columns(columns).rows(rows).route("/registration").build(), null, null, null);
    }

    private QueryOutcome queryDepartments(Map<String, Object> params) {
        String keyword = nullableString(params, "keyword");
        List<MasterDataQueryPort.DepartmentView> departments =
                masterDataQueryPort.searchDepartments(keyword == null ? "" : keyword, 20);
        if (departments.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到科室").message("没有找到匹配的科室。")
                    .route("/basic-data").build(), null, null, null);
        }
        List<String> columns = List.of("科室 id", "科室编号", "科室名称", "位置", "电话", "状态");
        List<List<String>> rows = departments.stream()
                .map(item -> List.of(format(item.id()), safe(item.code()), safe(item.name()),
                        safe(item.location()), safe(item.phone()), statusText(item.status())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("科室列表").message("共 " + rows.size() + " 个科室。")
                .columns(columns).rows(rows).route("/basic-data").build(), null, null, null);
    }

    private QueryOutcome queryDoctors(Map<String, Object> params) {
        String keyword = nullableString(params, "keyword");
        List<MasterDataQueryPort.DoctorView> doctors =
                masterDataQueryPort.searchDoctors(keyword == null ? "" : keyword, 20);
        if (doctors.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到医生").message("没有找到匹配的医生。")
                    .route("/basic-data").build(), null, null, null);
        }
        List<String> columns = List.of("医生 id", "医生编号", "姓名", "科室", "职称", "状态");
        List<List<String>> rows = doctors.stream()
                .map(item -> List.of(format(item.id()), safe(item.code()), safe(item.name()),
                        safe(item.departmentName()), safe(item.title()), statusText(item.status())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("医生列表").message("共 " + rows.size() + " 位医生。")
                .columns(columns).rows(rows).route("/basic-data").build(), null, null, null);
    }

    private QueryOutcome queryDashboard() {
        DashboardStats stats = dashboardService.getDashboardStats();
        List<String> columns = List.of("指标", "数值");
        List<List<String>> rows = List.of(
                List.of("今日挂号", String.valueOf(stats.getTodayRegCount())),
                List.of("候诊人数", String.valueOf(stats.getWaitingCount())),
                List.of("库存预警", String.valueOf(stats.getStockAlertCount())),
                List.of("今日已完成就诊", String.valueOf(stats.getCompletedCount())),
                List.of("待取药处方", String.valueOf(stats.getPendingDispenseCount())));
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("今日门诊概览").message("统计口径为今日实时数据。")
                .columns(columns).rows(rows).route("/dashboard").build(), null, null, null);
    }

    private QueryOutcome queryUsers(Map<String, Object> params) {
        String keyword = nullableString(params, "keyword");
        List<UserSummary> users = userSearchPort.search(keyword == null ? "" : keyword, 20);
        if (users.isEmpty()) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("未找到用户").message("没有找到匹配的账号。")
                    .route("/settings").build(), null, null, null);
        }
        List<String> columns = List.of("用户 id", "用户名", "姓名", "角色", "状态", "关联医生 id");
        List<List<String>> rows = users.stream()
                .map(item -> List.of(format(item.id()), safe(item.username()), safe(item.realName()),
                        ActionCatalog.roleLabel(item.role()), statusText(item.status()), format(item.doctorId())))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true).title("用户账号列表").message("共 " + rows.size() + " 个账号。")
                .columns(columns).rows(rows).route("/settings").build(), null, null, null);
    }

    private QueryOutcome queryCapabilities(CurrentUser user) {
        List<ActionDefinition> actions = actionCatalog.allowedFor(user);
        List<String> columns = List.of("模块", "操作", "类型", "说明", "必填参数");
        List<List<String>> rows = actions.stream()
                .map(action -> List.of(
                        domainLabel(action.domain()),
                        action.title(),
                        action.isQuery() ? "查询" : "写操作",
                        action.description(),
                        action.params().stream().filter(ActionDefinition.ActionParam::required)
                                .map(ActionDefinition.ActionParam::label)
                                .reduce((left, right) -> left + "、" + right).orElse("无")))
                .toList();
        return new QueryOutcome(AiAgentResult.builder()
                .found(true)
                .title("当前角色可用操作（" + ActionCatalog.roleLabel(user.roleValue()) + "）")
                .message("AI 只能执行下列与当前角色匹配的查询/操作；写操作仍需在操作表单确认后执行。")
                .columns(columns).rows(rows).route("/dashboard").build(), null, null, null);
    }

    // ------------------------------------------------------------------ 解析与格式化

    private MedicineView requireMedicine(Map<String, Object> params) {
        Long id = longValue(params, "medicineId");
        if (id != null) {
            MedicineView medicine = medicineOperationPort.findById(id);
            if (medicine == null) {
                throw new BusinessException(404, "药品不存在：#" + id);
            }
            return medicine;
        }
        String name = string(params, "medicineName", "");
        if (name.isBlank()) {
            name = string(params, "name", "");
        }
        if (name.isBlank()) {
            throw new BusinessException(422, "请先选择或填写药品名称");
        }
        final String resolvedName = name;
        List<MedicineView> matched = medicineOperationPort.listActive().stream()
                .filter(medicine -> sameName(medicine.name(), resolvedName))
                .toList();
        if (matched.isEmpty()) {
            throw new BusinessException(404, "未找到药品「" + resolvedName + "」");
        }
        if (matched.size() == 1) {
            return matched.get(0);
        }
        String spec = nullableString(params, "spec");
        if (spec != null) {
            List<MedicineView> bySpec = matched.stream()
                    .filter(medicine -> sameSpec(medicine.spec(), spec))
                    .toList();
            if (bySpec.size() == 1) {
                return bySpec.get(0);
            }
        }
        throw new BusinessException(422, "「" + name + "」存在多个规格，请在操作表单中选择具体药品（medicineId）");
    }

    private Optional<MedicineView> findMedicineByName(String name) {
        return medicineOperationPort.listActive().stream()
                .filter(medicine -> sameName(medicine.name(), name))
                .findFirst();
    }

    private PatientView requirePatient(Map<String, Object> params) {
        Long patientId = longValue(params, "patientId");
        if (patientId != null) {
            PatientView byId = patientOperationPort.findById(patientId);
            if (byId == null) {
                throw new BusinessException(404, "患者不存在：#" + patientId);
            }
            return byId;
        }
        String idCard = nullableString(params, "idCard");
        String name = nullableString(params, "patientName");
        if ((idCard == null || idCard.isBlank()) && (name == null || name.isBlank())) {
            throw new BusinessException(422, "请提供患者姓名或身份证号");
        }
        PatientOperationPort searchPort = patientOperationPort;
        List<PatientView> candidates = searchPort.search(idCard != null ? idCard : name, 10);
        List<PatientView> matched = candidates.stream()
                .filter(item -> (idCard != null && idCard.equals(item.idCard()))
                        || (name != null && name.equals(item.name())))
                .toList();
        if (matched.isEmpty()) {
            throw new BusinessException(404, "未找到患者「" + (name != null ? name : idCard) + "」");
        }
        if (matched.size() > 1) {
            throw new BusinessException(422, "存在多位同名患者，请提供身份证号精确定位");
        }
        return matched.get(0);
    }

    private Long requireId(Map<String, Object> params, String key, String label) {
        Long id = longValue(params, key);
        if (id == null || id <= 0) {
            throw new BusinessException(422, "请填写" + label);
        }
        return id;
    }

    private int requirePositiveInt(Map<String, Object> params, String key, String label) {
        Integer value = integer(params, key);
        if (value == null || value <= 0) {
            throw new BusinessException(422, label + "必须是大于 0 的整数");
        }
        return value;
    }

    private int positiveInt(Map<String, Object> params, String key, int defaultValue) {
        Integer value = integer(params, key);
        return value == null || value <= 0 ? defaultValue : value;
    }

    private static String string(Map<String, Object> params, String key, String defaultValue) {
        Object value = params.get(key);
        if (value == null) {
            return defaultValue;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? defaultValue : text;
    }

    private static String nullableString(Map<String, Object> params, String key) {
        String value = string(params, key, null);
        return value == null || value.isBlank() ? null : value;
    }

    private static Integer integer(Map<String, Object> params, String key) {
        Long value = longValue(params, key);
        if (value == null) {
            return null;
        }
        if (value > Integer.MAX_VALUE || value < Integer.MIN_VALUE) {
            throw new BusinessException(422, "数值超出允许范围，请填写更小的整数");
        }
        return value.intValue();
    }

    private static Long longValue(Map<String, Object> params, String key) {
        Object value = params == null ? null : params.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal decimal(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        String text = String.valueOf(value).trim().replace("¥", "").replace("元", "");
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new BusinessException(422, "金额格式不正确：" + text);
        }
    }

    private static LocalDate date(Map<String, Object> params, String key) {
        String value = nullableString(params, key);
        if (value == null) {
            return null;
        }
        try {
            if ("今天".equals(value) || "今日".equals(value)) {
                return LocalDate.now();
            }
            return LocalDate.parse(value);
        } catch (Exception e) {
            throw new BusinessException(422, "日期格式应为 yyyy-MM-dd：" + value);
        }
    }

    private static Boolean bool(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static boolean sameName(String left, String right) {
        return AgentTextUtils.normalize(left).equals(AgentTextUtils.normalize(right));
    }

    private static boolean sameSpec(String left, String right) {
        String normalizedLeft = AgentTextUtils.normalizeSpec(left);
        String normalizedRight = AgentTextUtils.normalizeSpec(right);
        return !normalizedRight.isEmpty() && normalizedLeft.equals(normalizedRight);
    }

    private AiAgentResult medicineRows(List<MedicineView> medicines, String title) {
        List<String> columns = List.of("药品", "规格", "单位", "库存", "安全库存", "零售价", "厂家", "最近入库时间");
        List<List<String>> rows = medicines.stream()
                .map(item -> List.of(
                        safe(item.name()),
                        safe(item.spec()),
                        safe(item.unit()),
                        format(item.stock()),
                        format(item.safetyStock()),
                        item.price() == null ? "-" : "¥" + item.price(),
                        safe(item.manufacturer()),
                        format(item.lastStockInTime())))
                .toList();
        return AiAgentResult.builder()
                .found(!rows.isEmpty()).title(title)
                .message(rows.isEmpty() ? "没有找到药品。" : "共 " + rows.size() + " 条记录。")
                .columns(columns).rows(rows).route("/pharmacy").build();
    }

    private AiAgentResult patientRows(List<PatientView> patients, String title) {
        List<String> columns = List.of("患者", "患者编号", "性别", "身份证号", "手机号", "过敏史");
        List<List<String>> rows = patients.stream()
                .map(item -> List.of(
                        safe(item.name()),
                        safe(item.code()),
                        genderText(item.gender()),
                        safe(item.idCard()),
                        safe(item.phone()),
                        safe(item.allergyInfo())))
                .toList();
        return AiAgentResult.builder()
                .found(!rows.isEmpty()).title(title)
                .message("共 " + rows.size() + " 位患者。")
                .columns(columns).rows(rows).route("/patients").build();
    }

    private static String domainLabel(String domain) {
        return switch (domain == null ? "" : domain) {
            case "pharmacy" -> "药品库存";
            case "clinical" -> "临床";
            case "masterdata" -> "基础数据";
            case "reporting" -> "报表";
            case "identity" -> "账号";
            default -> "系统";
        };
    }

    private static String genderText(Integer gender) {
        if (gender == null) return "-";
        return gender == 1 ? "男" : gender == 2 ? "女" : "未知";
    }

    private static String statusText(Integer status) {
        if (status == null) return "-";
        return status == 1 ? "启用" : "停用";
    }

    private static String logType(Integer type) {
        if (type == null) return "-";
        return switch (type) {
            case 1 -> "入库";
            case 2 -> "出库";
            case 3 -> "盘盈";
            case 4 -> "盘亏";
            case 5 -> "退药入库";
            default -> "其他";
        };
    }

    private static String format(Object value) {
        if (value == null) {
            return "-";
        }
        if (value instanceof LocalDateTime dateTime) {
            return DATE_TIME.format(dateTime);
        }
        if (value instanceof LocalDate date) {
            return DATE.format(date);
        }
        return String.valueOf(value);
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static void addChange(List<String> changes, String label, Object before, Object after) {
        String left = before == null ? "无" : String.valueOf(before);
        String right = after == null ? "无" : String.valueOf(after);
        if (!left.equals(right)) {
            changes.add(label + " " + left + " → " + right);
        }
    }

    /**
     * 查询结果：结果卡片 + 无结果时的建议动作。
     */
    public record QueryOutcome(
            AiAgentResult result,
            AiAgentSuggestion suggestion,
            String pendingActionId,
            Map<String, Object> pendingParams
    ) {
        public static QueryOutcome clarify(String question) {
            return new QueryOutcome(AiAgentResult.builder()
                    .found(false).title("需要补充信息").message(question).build(), null, null, null);
        }
    }
}
