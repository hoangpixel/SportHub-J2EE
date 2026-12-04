package com.sporthub.service.supportmail;

import com.sporthub.event.SupportEmailNotificationEvent.Kind;

public final class SupportEmailTemplate {
    private SupportEmailTemplate() {}

    public static String subject(Kind kind) {
        return switch (kind) {
            case CUSTOMER_MESSAGE_RECEIVED -> "SportHub - Có tin nhắn hỗ trợ mới từ khách hàng";
            case REQUEST_RECEIVED -> "SportHub - Đã tiếp nhận yêu cầu hỗ trợ";
            case PUBLIC_REPLY_RECEIVED -> "SportHub - Yêu cầu hỗ trợ có phản hồi mới";
        };
    }

    public static String body(Kind kind, long conversationId) {
        String notice =
                switch (kind) {
                    case CUSTOMER_MESSAGE_RECEIVED ->
                            "Một khách hàng vừa gửi tin nhắn trong hội thoại hỗ trợ cần bạn xử lý.";
                    case REQUEST_RECEIVED -> "SportHub đã tiếp nhận yêu cầu hỗ trợ của bạn.";
                    case PUBLIC_REPLY_RECEIVED ->
                            "Yêu cầu hỗ trợ của bạn có phản hồi mới từ bộ phận hỗ trợ.";
                };
        return "SportHub\n\n"
                + notice
                + "\nMã hội thoại: #"
                + conversationId
                + "\n\nVui lòng đăng nhập SportHub và mở mục Hỗ trợ để xem chi tiết."
                + "\nNội dung trao đổi không được đính kèm trong email này."
                + "\nĐây là email thông báo tự động. Vui lòng phản hồi trong SportHub.\n";
    }
}
