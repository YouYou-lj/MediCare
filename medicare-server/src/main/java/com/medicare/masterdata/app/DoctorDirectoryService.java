package com.medicare.masterdata.app;

import com.medicare.masterdata.infra.JpaDoctorRepository;
import com.medicare.masterdata.spi.DoctorDirectory;
import com.medicare.masterdata.domain.DoctorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@link DoctorDirectory} 端口实现：医生存在性查询。 */
@Service
@RequiredArgsConstructor
public class DoctorDirectoryService implements DoctorDirectory {

    private final JpaDoctorRepository doctorRepository;

    @Override
    public boolean exists(Long doctorId) {
        return doctorId != null && doctorRepository.existsByIdAndStatus(doctorId, DoctorStatus.ACTIVE.value());
    }

    @Override
    public boolean existsAny(Long doctorId) {
        return doctorId != null && doctorRepository.existsById(doctorId);
    }
}
