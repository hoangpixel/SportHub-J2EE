package com.sporthub.service.password;

public final class PasswordResetFault extends RuntimeException {
    private final int status;

    public PasswordResetFault(int status) {
        super(
                status == 429
                        ? "Có quá nhiều yêu cầu. Vui lòng thử lại sau."
                        : status == 503
                                ? "Chức năng tạm thời chưa sẵn sàng. Vui lòng thử lại sau."
                                : "Yêu cầu không hợp lệ hoặc đã hết hạn. Vui lòng yêu cầu mã mới.",
                null,
                false,
                true);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
