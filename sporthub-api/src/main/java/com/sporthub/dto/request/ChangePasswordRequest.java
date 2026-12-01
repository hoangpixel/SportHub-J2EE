package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChangePasswordRequest {

  // Required by the service only if the authenticated account already has a password.
  private String oldPassword;

  @NotBlank(message = "Mật khẩu mới không được để trống")
  @Size(min = 8, message = "Mật khẩu mới phải có ít nhất 8 ký tự")
  private String newPassword;

  @NotBlank(message = "Xác nhận mật khẩu không được để trống")
  private String confirmPassword;
}
