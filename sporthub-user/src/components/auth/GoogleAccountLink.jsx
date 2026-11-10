import { useState } from "react";
import GoogleSignIn from "./GoogleSignIn";
import { userService } from '@/services/userService';
import { publishCurrentUserProfile } from '@/services/currentUserProfile';
export default function GoogleAccountLink() {
  const [password, setPassword] = useState("");
  const [linked, setLinked] = useState(false);
  return (
    <section className="rounded-xl border border-border bg-card p-5 space-y-3">
      <h3 className="font-bold">Liên kết tài khoản Google</h3>
      <p className="text-xs text-muted-foreground">
        Xác nhận bằng mật khẩu SportHub hiện tại, sau đó chọn tài khoản Google
        muốn liên kết.
      </p>
      {linked ? (
        <p role="status" className="text-sm text-primary">
          Đã liên kết Google thành công.
        </p>
      ) : (
        <>
          <label className="block text-xs">
            Mật khẩu hiện tại
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
            />
          </label>
          <GoogleSignIn
            linking
            currentPassword={password}
            onSuccess={async () => {
              setPassword("");
              setLinked(true);
              try { publishCurrentUserProfile(await userService.getProfile()); } catch { /* Refresh on the next page load. */ }
            }}
          />
        </>
      )}
    </section>
  );
}
