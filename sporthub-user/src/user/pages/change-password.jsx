import { useState, useEffect } from 'react';
import { ShieldCheck, Eye, EyeOff, CheckCircle2, Loader2 } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import AccountLayout from '../components/account-layout';
import { userService } from '@/services/userService';
import { showToast, showSuccessAlert, showErrorAlert } from '@/services/toast';
import { cn } from '@/services/utils';

export default function UserChangePasswordPage() {
  const [showOldPassword, setShowOldPassword] = useState(false);
  const [showNewPassword, setShowNewPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [hasPassword, setHasPassword] = useState(null);
  useEffect(() => {
    let active = true;
    userService
      .getProfile()
      .then((profile) => {
        if (active) setHasPassword(profile.hasPassword !== false);
      })
      .catch(() => {
        if (active) setErrorMessage('Không thể tải trạng thái tài khoản. Vui lòng tải lại trang.');
      });
    return () => {
      active = false;
    };
  }, []);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setErrorMessage('');

    if (newPassword.length < 8) {
      setErrorMessage('Mật khẩu mới phải có ít nhất 8 ký tự.');
      return;
    }

    if (newPassword !== confirmPassword) {
      setErrorMessage('Mật khẩu xác nhận không khớp với mật khẩu mới.');
      showErrorAlert('Chưa khớp mật khẩu', 'Mật khẩu xác nhận không khớp với mật khẩu mới.');
      return;
    }

    if (currentPassword === newPassword) {
      setErrorMessage('Mật khẩu mới không được trùng với mật khẩu hiện tại.');
      return;
    }

    try {
      setIsLoading(true);
      await userService.changePassword({
        ...(hasPassword ? { oldPassword: currentPassword } : {}),
        newPassword: newPassword,
        confirmPassword: confirmPassword,
      });

      await showSuccessAlert(
        'Đổi mật khẩu thành công!',
        'Mật khẩu tài khoản của bạn đã được cập nhật an toàn.',
      );

      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      setHasPassword(true);
    } catch (error) {
      console.error('Change password error:', error);
      let msg = error.response?.data?.message;
      if (!msg && error.response?.data?.errors) {
        const firstKey = Object.keys(error.response.data.errors)[0];
        msg = error.response.data.errors[firstKey]?.[0];
      }
      if (!msg) {
        msg =
          error.response?.data?.title ||
          'Không thể đổi mật khẩu. Vui lòng kiểm tra lại mật khẩu hiện tại.';
      }
      setErrorMessage(msg);
      try {
        const profile = await userService.getProfile();
        setHasPassword(profile.hasPassword !== false);
      } catch {

      }
      showErrorAlert('Đổi mật khẩu thất bại', msg);
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <AccountLayout>
      <div className="flex-1">
        <div className="mb-6">
          <h1 className="text-2xl font-bold tracking-tight text-foreground">Đổi mật khẩu</h1>
          <p className="text-xs text-muted-foreground mt-1">
            Đặt mật khẩu mới để bảo vệ tài khoản và thông tin của bạn.
          </p>
        </div>

        <div className="grid gap-6 lg:grid-cols-3">
          <Card className="lg:col-span-2 rounded-2xl border-border shadow-sm">
            <CardContent className="p-6 sm:p-8">
              {errorMessage && (
                <div
                  role="alert"
                  className="mb-4 p-3 rounded-lg bg-destructive/10 border border-destructive/20 text-destructive text-xs font-medium"
                >
                  {errorMessage}
                </div>
              )}

              {hasPassword !== null && (
                <form onSubmit={handleSubmit} className="space-y-4">
                  {hasPassword && (
                    <div className="space-y-1.5">
                      <Label htmlFor="old-password" className="text-xs font-semibold">
                        Mật khẩu hiện tại
                      </Label>
                      <div className="relative">
                        <Input
                          id="old-password"
                          type={showOldPassword ? 'text' : 'password'}
                          placeholder="Nhập mật khẩu hiện tại"
                          className="bg-background text-sm pr-9"
                          value={currentPassword}
                          onChange={(e) => setCurrentPassword(e.target.value)}
                          required
                          disabled={isLoading}
                          autoComplete="current-password"
                        />
                        <button
                          type="button"
                          onClick={() => setShowOldPassword(!showOldPassword)}
                          className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                          disabled={isLoading}
                        >
                          {showOldPassword ? (
                            <EyeOff className="size-4" />
                          ) : (
                            <Eye className="size-4" />
                          )}
                        </button>
                      </div>
                    </div>
                  )}

                  <div className="space-y-1.5">
                    <Label htmlFor="new-password" className="text-xs font-semibold">
                      Mật khẩu mới
                    </Label>
                    <div className="relative">
                      <Input
                        id="new-password"
                        type={showNewPassword ? 'text' : 'password'}
                        placeholder="Tạo mật khẩu mới (tối thiểu 8 ký tự)"
                        className="bg-background text-sm pr-9"
                        value={newPassword}
                        onChange={(e) => setNewPassword(e.target.value)}
                        required
                        disabled={isLoading}
                        autoComplete="new-password"
                      />
                      <button
                        type="button"
                        onClick={() => setShowNewPassword(!showNewPassword)}
                        className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                        disabled={isLoading}
                      >
                        {showNewPassword ? (
                          <EyeOff className="size-4" />
                        ) : (
                          <Eye className="size-4" />
                        )}
                      </button>
                    </div>
                  </div>

                  <div className="space-y-1.5">
                    <Label htmlFor="confirm-password" className="text-xs font-semibold">
                      Xác nhận mật khẩu mới
                    </Label>
                    <div className="relative">
                      <Input
                        id="confirm-password"
                        type={showConfirmPassword ? 'text' : 'password'}
                        placeholder="Nhập lại mật khẩu mới"
                        className={cn(
                          'bg-background text-sm pr-9',
                          confirmPassword &&
                            confirmPassword !== newPassword &&
                            'border-destructive',
                        )}
                        value={confirmPassword}
                        onChange={(e) => setConfirmPassword(e.target.value)}
                        required
                        disabled={isLoading}
                        autoComplete="new-password"
                      />
                      <button
                        type="button"
                        onClick={() => setShowConfirmPassword(!showConfirmPassword)}
                        className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                        disabled={isLoading}
                      >
                        {showConfirmPassword ? (
                          <EyeOff className="size-4" />
                        ) : (
                          <Eye className="size-4" />
                        )}
                      </button>
                    </div>
                    {confirmPassword && confirmPassword !== newPassword && (
                      <p className="text-[11px] text-destructive mt-1 font-semibold">
                        ⚠️ Mật khẩu xác nhận chưa khớp.
                      </p>
                    )}
                  </div>

                  <Button
                    type="submit"
                    disabled={isLoading}
                    className="font-bold px-6 mt-4 flex items-center gap-2"
                  >
                    {isLoading && <Loader2 className="size-4 animate-spin" />}
                    {isLoading ? 'Đang cập nhật...' : 'Cập nhật mật khẩu'}
                  </Button>
                </form>
              )}
            </CardContent>
          </Card>


          <div className="lg:col-span-1">
            <Card className="rounded-2xl border-border bg-card shadow-sm">
              <CardContent className="p-6">
                <div className="flex size-12 items-center justify-center rounded-2xl bg-primary/10 text-primary mb-4">
                  <ShieldCheck className="size-6" />
                </div>
                <h3 className="font-bold text-base mb-2">Bảo mật tài khoản</h3>
                <p className="text-xs text-muted-foreground mb-4">
                  Sử dụng mật khẩu mạnh để bảo vệ tài khoản và thông tin cá nhân của bạn.
                </p>
                <ul className="space-y-2.5 text-xs">
                  <li className="flex items-center gap-2 text-foreground font-medium">
                    <CheckCircle2 className="size-4 text-emerald-500 shrink-0" />
                    Ít nhất 8 ký tự
                  </li>
                  <li className="flex items-center gap-2 text-foreground font-medium">
                    <CheckCircle2 className="size-4 text-emerald-500 shrink-0" />
                    Bao gồm chữ và số
                  </li>
                  <li className="flex items-center gap-2 text-foreground font-medium">
                    <CheckCircle2 className="size-4 text-emerald-500 shrink-0" />
                    Không sử dụng mật khẩu cũ
                  </li>
                </ul>
              </CardContent>
            </Card>
          </div>
        </div>
      </div>
    </AccountLayout>
  );
}
