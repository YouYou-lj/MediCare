package com.medicare.clinical.app;

import com.medicare.clinical.api.RegistrationVO;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.spi.ClinicalActionPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * AI 临床动作：复用叫号与发药服务，保证状态机、库存扣减和审计与页面操作一致。
 */
@Service
@RequiredArgsConstructor
public class ClinicalActionService implements ClinicalActionPort {

    private final RegistrationRepository registrationRepository;
    private final RegistrationService registrationService;
    private final PrescriptionService prescriptionService;

    @Override
    public Long callNextWaiting(Long doctorId) {
        List<RegistrationVO> waiting = registrationRepository.findTodayList(LocalDate.now(), 0);
        Long targetId = waiting.stream()
                .filter(Objects::nonNull)
                .filter(vo -> doctorId == null || doctorId.equals(vo.getDoctorId()))
                .min(Comparator.comparing(RegistrationVO::getSeqNo, Comparator.nullsLast(Integer::compareTo)))
                .map(RegistrationVO::getId)
                .orElse(null);
        if (targetId == null) {
            return null;
        }
        registrationService.callPatient(targetId);
        return targetId;
    }

    @Override
    public void dispensePrescription(Long prescriptionId) {
        prescriptionService.dispense(prescriptionId);
    }
}
