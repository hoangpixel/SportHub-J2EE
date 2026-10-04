const fs = require('fs');
let c = fs.readFileSync('sporthub-api/src/main/java/com/sporthub/service/CourtService.java', 'utf8');

const newMethod = `
    @Transactional
    public void deleteCourt(Long ownerId, Long courtId) {
        Court court = courtRepository.findById(courtId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân có id = " + courtId));

        if (!court.getVenue().getOwner().getId().equals(ownerId)) {
            throw new ForbiddenException("Bạn không có quyền xóa sân này");
        }

        try {
            courtRepository.delete(court);
            courtRepository.flush();
        } catch (Exception e) {
            throw new com.sporthub.exception.ConflictException("Không thể xóa sân này vì dữ liệu đã được liên kết (ví dụ: đã có lịch đặt hoặc giải đấu).");
        }
    }

    private CourtResponse toCourtResponse(Court court) {`;

c = c.replace('    private CourtResponse toCourtResponse(Court court) {', newMethod);
fs.writeFileSync('sporthub-api/src/main/java/com/sporthub/service/CourtService.java', c);
