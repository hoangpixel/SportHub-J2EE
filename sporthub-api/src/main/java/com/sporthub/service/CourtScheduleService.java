package com.sporthub.service;

import com.sporthub.dto.request.CourtScheduleRequest;
import com.sporthub.dto.response.CourtScheduleResponse;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.security.VenueManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CourtScheduleService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RankDemoCourtGate demoGate;

    private void arbitrateDemo() {
        if (demoGate != null) demoGate.metadata();
    }

    private final CourtScheduleRepository scheduleRepository;
    private final CourtRepository courtRepository;

    @Transactional(readOnly = true)
    public List<CourtScheduleResponse> getSchedules(Long courtId) {

        if (!courtRepository.existsById(courtId)) {
            throw new ResourceNotFoundException("Không tìm thấy court có id = " + courtId);
        }

        return scheduleRepository.findByCourtIdOrderByDayOfWeek(courtId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public List<CourtScheduleResponse> updateSchedules(
            Long ownerId, Long courtId, List<CourtScheduleRequest> requests) {
        arbitrateDemo();

        Court court =
                courtRepository
                        .findForUpdate(courtId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy court có id = " + courtId));

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền cập nhật schedule của court này");
        }

        Set<Integer> seenDays = new HashSet<>();

        for (CourtScheduleRequest req : requests) {

            if (req == null
                    || req.getDayOfWeek() == null
                    || req.getDayOfWeek() < 1
                    || req.getDayOfWeek() > 7
                    || req.getOpenTime() == null
                    || req.getCloseTime() == null) {
                throw new IllegalArgumentException(
                        "Mỗi lịch cần thứ từ 1 đến 7 và đầy đủ giờ mở, giờ đóng.");
            }
            if (!req.getOpenTime().isBefore(req.getCloseTime())) {
                throw new ConflictException(
                        "Giờ mở phải trước giờ đóng (thứ trong tuần = " + req.getDayOfWeek() + ")");
            }

            if (!seenDays.add(req.getDayOfWeek())) {
                throw new ConflictException("Lịch bị trùng thứ trong tuần: " + req.getDayOfWeek());
            }

            if (Boolean.FALSE.equals(req.getIsActive())) {
                continue;
            }
            if ((court.getVenue().getOpenTime() != null
                            && req.getOpenTime().isBefore(court.getVenue().getOpenTime()))
                    || (court.getVenue().getCloseTime() != null
                            && req.getCloseTime().isAfter(court.getVenue().getCloseTime()))) {
                throw new IllegalArgumentException(
                        "Giờ sân phải nằm trong giờ hoạt động của cơ sở: "
                                + court.getVenue().getOpenTime()
                                + " - "
                                + court.getVenue().getCloseTime()
                                + ". Vui lòng chỉnh giờ rồi lưu lịch tuần lại.");
            }
        }

        scheduleRepository.deleteByCourtId(courtId);
        scheduleRepository.flush();

        List<CourtSchedule> schedules =
                requests.stream()
                        .map(
                                req -> {
                                    CourtSchedule schedule = new CourtSchedule();
                                    schedule.setCourt(court);
                                    schedule.setDayOfWeek(req.getDayOfWeek());
                                    schedule.setOpenTime(req.getOpenTime());
                                    schedule.setCloseTime(req.getCloseTime());
                                    schedule.setIsActive(
                                            req.getIsActive() != null ? req.getIsActive() : true);
                                    schedule.setAvailable(schedule.getIsActive());
                                    return schedule;
                                })
                        .toList();

        return scheduleRepository.saveAll(schedules).stream().map(this::toResponse).toList();
    }

    private CourtScheduleResponse toResponse(CourtSchedule s) {

        return new CourtScheduleResponse(
                s.getId(),
                s.getCourt().getId(),
                s.getDayOfWeek(),
                s.getOpenTime(),
                s.getCloseTime(),
                s.getIsActive(),
                s.getCreatedAt(),
                s.getUpdatedAt());
    }
}
