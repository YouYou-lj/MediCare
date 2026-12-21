package com.medicare.clinical.app;

import com.medicare.clinical.domain.Patient;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.clinical.spi.PatientDraft;
import com.medicare.clinical.spi.PatientOperationPort;
import com.medicare.clinical.spi.PatientView;
import com.medicare.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * {@link PatientOperationPort} 实现：AI 患者查询/建档/修改。
 *
 * <p>写操作复用 {@link PatientService}（身份证唯一、审计、缓存失效与页面一致）。
 */
@Service
@RequiredArgsConstructor
public class PatientOperationService implements PatientOperationPort {

    private static final int MAX_LIMIT = 20;

    private final PatientRepository patientRepository;
    private final PatientService patientService;

    @Override
    public List<PatientView> search(String keyword, int limit) {
        int size = clamp(limit);
        List<Patient> patients = (keyword == null || keyword.isBlank())
                ? patientRepository.findAll(PageRequest.of(0, size)).getContent()
                : patientRepository.search(keyword.trim(), PageRequest.of(0, size)).getContent();
        return patients.stream().map(PatientOperationService::toView).toList();
    }

    @Override
    public List<PatientView> listRecent(int limit) {
        int size = limit <= 0 ? 200 : Math.min(limit, 2000);
        return patientRepository.findAll(PageRequest.of(0, size,
                        org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "id")))
                .getContent().stream().map(PatientOperationService::toView).toList();
    }

    @Override
    public PatientView findById(Long id) {
        if (id == null) {
            return null;
        }
        return patientRepository.findById(id).map(PatientOperationService::toView).orElse(null);
    }

    @Override
    public PatientView create(PatientDraft draft) {
        if (draft == null || draft.name() == null || draft.name().isBlank()) {
            throw new BusinessException(422, "患者姓名不能为空");
        }
        if (draft.idCard() == null || draft.idCard().isBlank()) {
            throw new BusinessException(422, "患者身份证号不能为空");
        }
        if (draft.gender() == null) {
            throw new BusinessException(422, "患者性别不能为空（1=男，2=女）");
        }
        Patient patient = new Patient();
        patient.setName(draft.name().trim());
        patient.setIdCard(draft.idCard().trim());
        patient.setGender(draft.gender());
        patient.setBirthDate(draft.birthDate());
        patient.setPhone(blankToNull(draft.phone()));
        patient.setAddress(blankToNull(draft.address()));
        patient.setAllergyInfo(blankToNull(draft.allergyInfo()));
        return toView(patientService.create(patient));
    }

    @Override
    public PatientView update(Long id, PatientDraft patch) {
        Patient existing = patientRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "患者不存在"));
        if (patch == null) {
            throw new BusinessException(400, "没有需要修改的字段");
        }
        Patient merged = new Patient();
        merged.setName(patch.name() == null || patch.name().isBlank() ? existing.getName() : patch.name().trim());
        merged.setIdCard(patch.idCard() == null || patch.idCard().isBlank() ? existing.getIdCard() : patch.idCard().trim());
        merged.setGender(patch.gender() == null ? existing.getGender() : patch.gender());
        merged.setBirthDate(patch.birthDate() == null ? existing.getBirthDate() : patch.birthDate());
        merged.setPhone(patch.phone() == null ? existing.getPhone() : blankToNull(patch.phone()));
        merged.setAddress(patch.address() == null ? existing.getAddress() : blankToNull(patch.address()));
        merged.setAllergyInfo(patch.allergyInfo() == null ? existing.getAllergyInfo() : blankToNull(patch.allergyInfo()));
        return toView(patientService.update(id, merged));
    }

    private static int clamp(int limit) {
        return limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static PatientView toView(Patient patient) {
        return new PatientView(
                patient.getId(),
                patient.getCode(),
                patient.getName(),
                patient.getIdCard(),
                patient.getGender(),
                patient.getBirthDate(),
                patient.getPhone(),
                patient.getAddress(),
                patient.getAllergyInfo());
    }
}
