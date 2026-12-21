package com.medicare.masterdata.app;

import com.medicare.entity.Department;
import com.medicare.entity.Doctor;
import com.medicare.masterdata.spi.MasterDataQueryPort;
import com.medicare.masterdata.infra.JpaDepartmentRepository;
import com.medicare.masterdata.infra.JpaDoctorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@link MasterDataQueryPort} 实现：AI 查询科室与医生目录。
 */
@Service
@RequiredArgsConstructor
public class MasterDataQueryService implements MasterDataQueryPort {

    private static final int MAX_LIMIT = 20;

    private final JpaDepartmentRepository departmentRepository;
    private final JpaDoctorRepository doctorRepository;

    @Override
    public List<DepartmentView> searchDepartments(String keyword, int limit) {
        int size = clamp(limit);
        String normalized = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return departmentRepository.searchByKeyword(normalized, PageRequest.of(0, size)).stream()
                .map(item -> new DepartmentView(item.getId(), item.getCode(), item.getName(),
                        item.getLocation(), item.getPhone(), item.getStatus()))
                .toList();
    }

    @Override
    public List<DoctorView> searchDoctors(String keyword, int limit) {
        int size = clamp(limit);
        String normalized = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<Doctor> doctors = doctorRepository.searchByKeyword(normalized, PageRequest.of(0, size));
        Map<Long, String> departmentNames = new LinkedHashMap<>();
        departmentRepository.findAllById(doctors.stream().map(Doctor::getDepartmentId).distinct().toList())
                .forEach(department -> departmentNames.put(department.getId(), department.getName()));
        return doctors.stream()
                .map(doctor -> new DoctorView(doctor.getId(), doctor.getCode(), doctor.getName(),
                        departmentNames.get(doctor.getDepartmentId()), doctor.getTitle(), doctor.getStatus()))
                .toList();
    }

    private static int clamp(int limit) {
        return limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
    }
}
