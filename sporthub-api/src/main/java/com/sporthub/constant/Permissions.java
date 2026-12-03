package com.sporthub.constant;

import java.util.List;

public final class Permissions {

    private Permissions() {
    }

    // ==============================
    // DASHBOARD
    // ==============================
    public static final String VIEW_ADMIN_DASHBOARD = "VIEW_ADMIN_DASHBOARD";
    public static final String VIEW_OWNER_DASHBOARD = "VIEW_OWNER_DASHBOARD";

    // ==============================
    // USER
    // ==============================
    public static final String VIEW_USERS = "VIEW_USERS";
    public static final String CREATE_USER = "CREATE_USER";
    public static final String UPDATE_USER = "UPDATE_USER";
    public static final String DELETE_USER = "DELETE_USER";

    public static final String UPDATE_USER_STATUS = "UPDATE_USER_STATUS";
    public static final String UPDATE_USER_ROLES = "UPDATE_USER_ROLES";

    // ==============================
    // ROLE / PERMISSION
    // ==============================
    public static final String VIEW_ROLES = "VIEW_ROLES";
    public static final String VIEW_PERMISSIONS = "VIEW_PERMISSIONS";
    public static final String MANAGE_ROLE_PERMISSIONS = "MANAGE_ROLE_PERMISSIONS";

    // ==============================
    // SPORT
    // ==============================
    public static final String VIEW_SPORTS = "VIEW_SPORTS";
    public static final String CREATE_SPORT = "CREATE_SPORT";
    public static final String UPDATE_SPORT = "UPDATE_SPORT";
    public static final String DELETE_SPORT = "DELETE_SPORT";

    // ==============================
    // VENUE
    // ==============================
    public static final String VIEW_VENUES = "VIEW_VENUES";
    public static final String CREATE_VENUE = "CREATE_VENUE";
    public static final String UPDATE_OWN_VENUE = "UPDATE_OWN_VENUE";

    // ==============================
    // COURT
    // ==============================
    public static final String VIEW_COURTS = "VIEW_COURTS";
    public static final String MANAGE_OWN_COURTS = "MANAGE_OWN_COURTS";

    // ==============================
    // BOOKING
    // ==============================
    public static final String CREATE_BOOKING = "CREATE_BOOKING";
    public static final String VIEW_OWN_BOOKINGS = "VIEW_OWN_BOOKINGS";
    public static final String VIEW_OWNER_BOOKINGS = "VIEW_OWNER_BOOKINGS";
    public static final String MANAGE_BOOKINGS = "MANAGE_BOOKINGS";

    // ==============================
    // PAYMENT
    // ==============================
    public static final String VIEW_PAYMENTS = "VIEW_PAYMENTS";
    public static final String REFUND_PAYMENT = "REFUND_PAYMENT";

    // ==============================
    // VOUCHER
    // ==============================
    public static final String VIEW_VOUCHERS = "VIEW_VOUCHERS";
    public static final String MANAGE_VOUCHERS = "MANAGE_VOUCHERS";

    // ==============================
    // REVIEW
    // ==============================
    public static final String CREATE_REVIEW = "CREATE_REVIEW";
    public static final String MODERATE_REVIEWS = "MODERATE_REVIEWS";

    // ==============================
    // TEAM
    // ==============================
    public static final String VIEW_TEAMS = "VIEW_TEAMS";
    public static final String CREATE_TEAM = "CREATE_TEAM";
    public static final String MANAGE_TEAMS = "MANAGE_TEAMS";

    // ==============================
    // TOURNAMENT
    // ==============================
    public static final String VIEW_TOURNAMENTS = "VIEW_TOURNAMENTS";
    public static final String REGISTER_TOURNAMENT = "REGISTER_TOURNAMENT";
    public static final String MANAGE_TOURNAMENTS = "MANAGE_TOURNAMENTS";
    public static final String DELETE_TOURNAMENTS = "DELETE_TOURNAMENTS";

    // ==============================
    // MATCH
    // ==============================
    public static final String VIEW_MATCHES = "VIEW_MATCHES";
    public static final String MANAGE_MATCHES = "MANAGE_MATCHES";
    public static final String MANAGE_RANK_SEASONS = "MANAGE_RANK_SEASONS";

    public static final String VIEW_USER_SPORT_RANKS = "VIEW_USER_SPORT_RANKS";

    public static final String FINALIZE_RANK_SEASONS = "FINALIZE_RANK_SEASONS";

    // ==============================
    // SUPPORT
    // ==============================
    public static final String VIEW_SUPPORT = "VIEW_SUPPORT";
    public static final String MANAGE_SUPPORT = "MANAGE_SUPPORT";
    public static final String VIEW_GENERAL_SUPPORT = "VIEW_GENERAL_SUPPORT";
    public static final String MANAGE_GENERAL_SUPPORT = "MANAGE_GENERAL_SUPPORT";

    // ==============================
    // LEGACY BOOTSTRAP PERMISSIONS (unchanged; not the full effective ADMIN catalog)
    // ==============================
    public static final String DELETE_OWN_VENUE = "DELETE_OWN_VENUE";
    public static final String OPERATE_COURTS = "OPERATE_COURTS";
    public static final List<String> ALL = List.of(
            OPERATE_COURTS,
            DELETE_OWN_VENUE,

            // Dashboard
            VIEW_ADMIN_DASHBOARD,
            VIEW_OWNER_DASHBOARD,

            // User
            VIEW_USERS,
            CREATE_USER,
            UPDATE_USER,
            DELETE_USER,
            UPDATE_USER_STATUS,
            UPDATE_USER_ROLES,

            // Role / Permission
            VIEW_ROLES,
            VIEW_PERMISSIONS,
            MANAGE_ROLE_PERMISSIONS,

            // Sport
            VIEW_SPORTS,
            CREATE_SPORT,
            UPDATE_SPORT,
            DELETE_SPORT,

            // Venue
            VIEW_VENUES,
            CREATE_VENUE,
            UPDATE_OWN_VENUE,

            // Court
            VIEW_COURTS,
            MANAGE_OWN_COURTS,

            // Booking
            CREATE_BOOKING,
            VIEW_OWN_BOOKINGS,
            VIEW_OWNER_BOOKINGS,
            MANAGE_BOOKINGS,

            // Payment
            VIEW_PAYMENTS,
            REFUND_PAYMENT,

            // Voucher
            VIEW_VOUCHERS,
            MANAGE_VOUCHERS,

            // Review
            CREATE_REVIEW,
            MODERATE_REVIEWS,

            // Team
            VIEW_TEAMS,
            CREATE_TEAM,
            MANAGE_TEAMS,

            // Tournament
            VIEW_TOURNAMENTS,
            REGISTER_TOURNAMENT,
            MANAGE_TOURNAMENTS,
            DELETE_TOURNAMENTS,

            // Match
            VIEW_MATCHES,
            MANAGE_MATCHES,

            // Support
            VIEW_SUPPORT,
            MANAGE_SUPPORT,
            VIEW_GENERAL_SUPPORT,
            MANAGE_GENERAL_SUPPORT
    );
    /** Non-ADMIN requires explicit grants. Kept out of legacy ALL to prevent automatic provisioning. */
    public static final List<String> EXPLICIT_GRANT_ONLY = List.of(MANAGE_RANK_SEASONS, FINALIZE_RANK_SEASONS);

    /** Existing Phase12E ADMIN privileges remain unchanged. */
    public static final List<String> ADMIN_EFFECTIVE = java.util.stream.Stream.concat(ALL.stream(), EXPLICIT_GRANT_ONLY.stream()).toList();

    /** Metadata/save allowlist. Rank reads require an actual grant even for ADMIN. */
    public static final List<String> CATALOG = java.util.stream.Stream.concat(ADMIN_EFFECTIVE.stream(), java.util.stream.Stream.of(VIEW_USER_SPORT_RANKS)).toList();

    public static String catalogDescription(String code, String persistedDescription) {
        return switch (code) {
            case VIEW_MATCHES -> "Xem danh sách và thông tin trận đấu trong phạm vi cơ sở được phép; không xếp lịch hay ghi kết quả";
            case MANAGE_MATCHES -> "Điều hành trận: xem đội hình, bắt đầu trận, xác nhận tinh thần thể thao và ghi kết quả trong phạm vi được phép";
            case VIEW_TOURNAMENTS -> "Xem danh sách, chi tiết, nhánh đấu và kết quả giải; không thay đổi cấu hình";
            case MANAGE_TOURNAMENTS -> "Tạo/sửa giải, cập nhật ảnh, duyệt đội, sinh nhánh và xếp sân; backend kiểm tra thêm quyền/phạm vi trận";
            case VIEW_USER_SPORT_RANKS -> "Read persisted user Sport Ranks; explicit grant required for every role, including ADMIN";
            case MANAGE_RANK_SEASONS -> "Quản lý vòng đời mùa xếp hạng; không bao gồm chốt mùa và reset Elo";
            case FINALIZE_RANK_SEASONS -> "Chốt mùa xếp hạng và reset Elo; ADMIN có quyền hiệu lực; tài khoản khác cần grant riêng";
            default -> persistedDescription;
        };
    }
}