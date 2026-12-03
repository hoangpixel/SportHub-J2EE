package com.sporthub.seeder;

import com.sporthub.constant.Permissions;
import com.sporthub.constant.Roles;
import com.sporthub.entity.Permission;
import com.sporthub.entity.Role;
import com.sporthub.entity.RolePermission;
import com.sporthub.entity.RolePermissionId;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.RolePermissionRepository;
import com.sporthub.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PermissionSeeder {

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;

    /** Catalog-only callers cannot reset role assignments. Startup supplies only newly created roles. */
    public void seed() { seed(java.util.Set.of()); }

    public void seed(java.util.Set<String> newlyCreatedRoles) {

        // 1. Tạo toàn bộ permission chưa tồn tại
        for (String permissionCode : Permissions.CATALOG) {
            createPermissionIfNotExists(permissionCode);
        }

        // 2. Lấy các role hệ thống
        Role userRole = getRole(Roles.USER);
        Role ownerRole = getRole(Roles.OWNER);
        Role staffRole = getRole(Roles.STAFF);
        Role adminRole = getRole(Roles.ADMIN);

        // ==============================
        // USER
        // ==============================
        List<String> userPermissions = List.of(
                Permissions.VIEW_SPORTS,
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,

                Permissions.CREATE_BOOKING,
                Permissions.VIEW_OWN_BOOKINGS,

                Permissions.VIEW_VOUCHERS,

                Permissions.CREATE_REVIEW,

                Permissions.VIEW_TEAMS,
                Permissions.CREATE_TEAM,

                Permissions.VIEW_TOURNAMENTS,
                Permissions.REGISTER_TOURNAMENT,

                Permissions.VIEW_MATCHES
        );

        // ==============================
        // OWNER
        // USER + quyền quản lý sân
        // ==============================
        List<String> ownerPermissions = List.of(
                Permissions.VIEW_SPORTS,
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,

                Permissions.CREATE_BOOKING,
                Permissions.VIEW_OWN_BOOKINGS,

                Permissions.VIEW_VOUCHERS,
                Permissions.MANAGE_VOUCHERS,
                Permissions.CREATE_REVIEW,
                Permissions.MODERATE_REVIEWS,

                Permissions.VIEW_TEAMS,
                Permissions.CREATE_TEAM,

                Permissions.VIEW_TOURNAMENTS,
                Permissions.REGISTER_TOURNAMENT,
                Permissions.MANAGE_TOURNAMENTS,
                Permissions.DELETE_TOURNAMENTS,

                Permissions.VIEW_MATCHES,
                Permissions.MANAGE_MATCHES,

                Permissions.VIEW_OWNER_DASHBOARD,

                Permissions.CREATE_VENUE,
                Permissions.UPDATE_OWN_VENUE,
                Permissions.DELETE_OWN_VENUE,
                Permissions.MANAGE_OWN_COURTS,

                Permissions.VIEW_OWNER_BOOKINGS,
                Permissions.MANAGE_BOOKINGS,
                Permissions.OPERATE_COURTS,

                Permissions.VIEW_PAYMENTS
        );

        // ==============================
        // STAFF
        // ==============================
        List<String> staffPermissions = List.of(
                Permissions.VIEW_USERS,

                Permissions.VIEW_SPORTS,
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,

                Permissions.MANAGE_BOOKINGS,
                Permissions.OPERATE_COURTS,

                Permissions.VIEW_PAYMENTS,

                Permissions.VIEW_VOUCHERS,

                Permissions.MODERATE_REVIEWS,

                Permissions.VIEW_TEAMS,
                Permissions.VIEW_TOURNAMENTS,
                Permissions.VIEW_MATCHES,

                Permissions.VIEW_SUPPORT,
                Permissions.MANAGE_SUPPORT
        );

        // USER / OWNER / STAFF chỉ seed mặc định nếu chưa được cấu hình
        if (newlyCreatedRoles.contains(Roles.USER)) assignDefaultsIfEmpty(userRole, userPermissions);
        if (newlyCreatedRoles.contains(Roles.OWNER)) assignDefaultsIfEmpty(ownerRole, ownerPermissions);
        if (newlyCreatedRoles.contains(Roles.STAFF)) assignDefaultsIfEmpty(staffRole, staffPermissions);

        // Owner-approved fresh ADMIN only: persist the full catalog. Existing roles/revocations are untouched.
        if (newlyCreatedRoles.contains(Roles.ADMIN)) assignDefaultsIfEmpty(adminRole, Permissions.CATALOG);
    }

    private Role getRole(String roleName) {
        return roleRepository.findByName(roleName)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Không tìm thấy role: " + roleName
                        )
                );
    }

        private void createPermissionIfNotExists(String code) {

        var existing = permissionRepository.findByCode(code);
        if (existing.isPresent()) {
            if (!code.equals(existing.get().getCode()) || existing.get().getId() == null || existing.get().getId() <= 0)
                throw new IllegalStateException("Canonical permission identity unavailable");
            return;
        }
        Permission permission = new Permission();
        permission.setCode(code);
        permission.setDescription(Permissions.catalogDescription(code, createDescription(code)));
        permissionRepository.save(permission);
        }

    private void assignDefaultsIfEmpty(
            Role role,
            List<String> permissionCodes) {

        List<RolePermission> existingPermissions =
                rolePermissionRepository.findByRole_Id(role.getId());

        if (!existingPermissions.isEmpty()) {
            return;
        }

        assignPermissions(role, permissionCodes);
    }

    private void assignPermissions(
            Role role,
            List<String> permissionCodes) {

        for (String code : permissionCodes) {

            Permission permission =
                    permissionRepository.findByCode(code)
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Không tìm thấy permission: " + code
                                    )
                            );

            boolean exists =
                    rolePermissionRepository
                            .existsByRole_IdAndPermission_Id(
                                    role.getId(),
                                    permission.getId()
                            );

            if (exists) {
                continue;
            }

            RolePermission rolePermission = new RolePermission();

            rolePermission.setId(
                    new RolePermissionId(
                            role.getId(),
                            permission.getId()
                    )
            );

            rolePermission.setRole(role);
            rolePermission.setPermission(permission);

            rolePermissionRepository.save(rolePermission);
        }
    }

    private String createDescription(String code) {

        return switch (code) {

            // Dashboard
            case Permissions.VIEW_ADMIN_DASHBOARD ->
                    "Xem dashboard quản trị";

            case Permissions.VIEW_OWNER_DASHBOARD ->
                    "Xem dashboard chủ sân";

            // User
            case Permissions.VIEW_USERS ->
                    "Xem danh sách người dùng";

            case Permissions.CREATE_USER ->
                    "Tạo tài khoản người dùng";

            case Permissions.UPDATE_USER ->
                    "Cập nhật thông tin người dùng";

            case Permissions.DELETE_USER ->
                    "Xóa hoặc vô hiệu hóa người dùng";

            case Permissions.UPDATE_USER_STATUS ->
                    "Cập nhật trạng thái tài khoản";

            case Permissions.UPDATE_USER_ROLES ->
                    "Cập nhật vai trò người dùng";

            // Role / Permission
            case Permissions.VIEW_ROLES ->
                    "Xem danh sách vai trò";

            case Permissions.VIEW_PERMISSIONS ->
                    "Xem danh sách quyền";

            case Permissions.MANAGE_ROLE_PERMISSIONS ->
                    "Cấu hình quyền cho vai trò";

            // Sport
            case Permissions.VIEW_SPORTS ->
                    "Xem danh sách môn thể thao";

            case Permissions.CREATE_SPORT ->
                    "Tạo môn thể thao";

            case Permissions.UPDATE_SPORT ->
                    "Cập nhật môn thể thao";

            case Permissions.DELETE_SPORT ->
                    "Xóa môn thể thao";

            // Venue
            case Permissions.VIEW_VENUES ->
                    "Xem danh sách cơ sở";

            case Permissions.CREATE_VENUE ->
                    "Tạo cơ sở thể thao";

            case Permissions.UPDATE_OWN_VENUE ->
                    "Cập nhật cơ sở của mình";

            case Permissions.DELETE_OWN_VENUE ->
                    "Xóa cơ sở của mình";

            // Court
            case Permissions.VIEW_COURTS ->
                    "Xem danh sách sân";

            case Permissions.MANAGE_OWN_COURTS ->
                    "Quản lý sân của mình";

            case Permissions.OPERATE_COURTS ->
                    "Vận hành sân tại cơ sở được phân công";

            // Booking
            case Permissions.CREATE_BOOKING ->
                    "Tạo phiếu đặt sân";

            case Permissions.VIEW_OWN_BOOKINGS ->
                    "Xem lịch đặt sân của mình";

            case Permissions.VIEW_OWNER_BOOKINGS ->
                    "Xem lịch đặt tại cơ sở của mình";

            case Permissions.MANAGE_BOOKINGS ->
                    "Quản lý phiếu đặt sân";

            // Payment
            case Permissions.VIEW_PAYMENTS ->
                    "Xem giao dịch thanh toán";

            case Permissions.REFUND_PAYMENT ->
                    "Thực hiện hoàn tiền";

            // Voucher
            case Permissions.VIEW_VOUCHERS ->
                    "Xem voucher";

            case Permissions.MANAGE_VOUCHERS ->
                    "Quản lý voucher";

            // Review
            case Permissions.CREATE_REVIEW ->
                    "Tạo đánh giá";

            case Permissions.MODERATE_REVIEWS ->
                    "Kiểm duyệt đánh giá";

            // Team
            case Permissions.VIEW_TEAMS ->
                    "Xem danh sách đội";

            case Permissions.CREATE_TEAM ->
                    "Tạo đội";

            case Permissions.MANAGE_TEAMS ->
                    "Quản lý đội";

            // Tournament
            case Permissions.VIEW_TOURNAMENTS ->
                    "Xem giải đấu";

            case Permissions.REGISTER_TOURNAMENT ->
                    "Đăng ký tham gia giải đấu";

            case Permissions.MANAGE_TOURNAMENTS ->
                    "Quản lý giải đấu";

            case Permissions.DELETE_TOURNAMENTS ->
                    "Xóa giải đấu";

            // Match
            case Permissions.VIEW_MATCHES ->
                    "Xem trận đấu";

            case Permissions.MANAGE_MATCHES ->
                    "Quản lý trận đấu và kết quả";

            case Permissions.MANAGE_RANK_SEASONS ->
                    "Quản lý mùa xếp hạng";

            // Support
            case Permissions.VIEW_GENERAL_SUPPORT -> "Xem hỗ trợ chung SportHub (cấp tường minh)";
            case Permissions.MANAGE_GENERAL_SUPPORT -> "Xử lý hỗ trợ chung SportHub (cấp tường minh)";
            case Permissions.VIEW_SUPPORT ->
                    "Xem yêu cầu hỗ trợ";

            case Permissions.MANAGE_SUPPORT ->
                    "Quản lý và phản hồi hỗ trợ";

            default ->
                    code;
        };
    }
}
