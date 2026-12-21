package com.medicare.clinical.app;

import com.medicare.clinical.api.ScheduleVO;
import com.medicare.clinical.domain.Schedule;
import com.medicare.exception.BusinessException;
import com.medicare.masterdata.spi.DoctorDirectory;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.clinical.infra.ScheduleRepository;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 排班服务 — 排班 CRUD + 可用号源查询。
 * <p>
 * 创建排班时自动将 remainSlots 设为 totalSlots；
 * 挂号时通过 ScheduleRepository.decrementRemain() 原子扣减号源。
 * 查询结果使用 Redis 缓存，写操作后自动清理缓存。
 */
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "schedules")
public class ScheduleService {

    private final ScheduleRepository scheduleRepository;
    private final DoctorDirectory doctorDirectory;

    /**
     * 排班分页列表（接口投影）—— 不做 Redis 缓存：分页键基数大且 JDK 动态代理类无法反序列化。
     * <p>排序由原生 SQL 的 work_date, time_slot 决定，Pageable 不带 Sort（否则会叠加第二条 ORDER BY）。
     */
    public PageResponse<ScheduleVO> findScheduleVOList(PageQuery query, LocalDate date, Long deptId) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Page<ScheduleVO> page = scheduleRepository.findScheduleVOList(date, deptId,
                PageRequest.of(pageQuery.page(), pageQuery.size()));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    /** 可用号源分页列表（remainSlots > 0） */
    public PageResponse<ScheduleVO> findAvailableSchedules(PageQuery query, LocalDate date, Long deptId) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Page<ScheduleVO> page = scheduleRepository.findAvailableSchedules(date, deptId,
                PageRequest.of(pageQuery.page(), pageQuery.size()));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    @Cacheable(key = "#id", unless = "#result == null")
    public Schedule findById(Long id) {
        return scheduleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "排班不存在"));
    }

    @CacheEvict(allEntries = true)
    public Schedule create(Schedule schedule) {
        if (!doctorDirectory.exists(schedule.getDoctorId())) {
            throw new BusinessException("医生不存在或已停用");
        }
        schedule.setRemainSlots(schedule.getTotalSlots());
        schedule = scheduleRepository.save(schedule);
        schedule.setCode(CodeUtils.generateCode("SCH", schedule.getId()));
        return scheduleRepository.save(schedule);
    }

    /**
     * 更新排班 —— 剩余号源由服务端权威重算，不信任请求体。
     * <p>
     * 号源总数变化时按差额平移剩余号源：{@code remainSlots = remainSlots + (newTotal - oldTotal)}，
     * 已用号数（{@code oldTotal - remainSlots}）保持不变；重算结果 &lt; 0 说明新总数小于已用号数，
     * 直接 409 拒绝，避免把已挂出的号「改没了」。
     */
    @CacheEvict(allEntries = true)
    @Transactional
    public Schedule update(Long id, Schedule schedule) {
        // 先取数据库行锁（与挂号扣减/取消回补的原子 UPDATE 串行化），再读取最新值按差额重算。
        scheduleRepository.lockForUpdate(id);
        Schedule existing = findById(id);
        if (!doctorDirectory.exists(schedule.getDoctorId())) {
            throw new BusinessException("医生不存在或已停用");
        }
        int oldTotal = existing.getTotalSlots() == null ? 0 : existing.getTotalSlots();
        int newTotal = schedule.getTotalSlots() == null ? 0 : schedule.getTotalSlots();
        int remainSlots = (existing.getRemainSlots() == null ? 0 : existing.getRemainSlots()) + (newTotal - oldTotal);
        if (remainSlots < 0) {
            throw new BusinessException(409, "号源总数不能小于已用号数");
        }
        existing.setDoctorId(schedule.getDoctorId());
        existing.setWorkDate(schedule.getWorkDate());
        existing.setTimeSlot(schedule.getTimeSlot());
        existing.setTotalSlots(newTotal);
        existing.setRemainSlots(remainSlots);
        return scheduleRepository.save(existing);
    }

    @CacheEvict(allEntries = true)
    public void delete(Long id) {
        if (!scheduleRepository.existsById(id)) {
            throw new BusinessException("排班不存在");
        }
        scheduleRepository.deleteById(id);
    }
}
