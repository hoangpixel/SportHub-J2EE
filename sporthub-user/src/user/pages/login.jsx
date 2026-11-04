import GoogleSignIn from "@/components/auth/GoogleSignIn";
import { finishLogin } from "@/services/loginSession";
import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Eye, EyeOff, Loader2 } from "lucide-react";
import Swal from "sweetalert2";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import axiosClient from "@/config/axiosClient";

export default function UserLoginPage() {
  const navigate = useNavigate();
  const [showPassword, setShowPassword] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();

    try {
      setIsSubmitting(true);
      const response = await axiosClient.post("/auth/login", {
        username,
        password,
      });

      await finishLogin(response.data, navigate);
    } catch (error) {
      console.error("Lỗi đăng nhập:", error);

      // Lấy câu thông báo lỗi từ server nếu có
      const errorMsg =
        error.response?.data?.message ||
        (typeof error.response?.data === "string"
          ? error.response.data
          : null) ||
        "Tài khoản hoặc mật khẩu không chính xác!";

      Swal.fire({
        icon: "error",
        title: "Đăng nhập thất bại",
        text: errorMsg,
        confirmButtonColor: "#ef4444",
      });
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleForgotPassword = (e) => {
    e.preventDefault();
    Swal.fire({
      icon: "info",
      title: "Quên mật khẩu?",
      text: "Tính năng gửi email lấy lại mật khẩu tự động đang được bảo trì. Bạn vui lòng liên hệ Admin qua khung chat hỗ trợ nhé!",
      confirmButtonColor: "#10b981",
    });
  };

  return (
    <div className="min-h-screen bg-[#f8fafc] dark:bg-[#0f1115] flex items-center justify-center p-4 sm:p-6 lg:p-8">
      <div className="w-full max-w-4xl bg-card rounded-2xl border border-border shadow-xl overflow-hidden grid md:grid-cols-2">
        {/* Left Hero Card */}
        <div className="relative bg-gradient-to-br from-primary via-primary/90 to-blue-700 p-8 text-primary-foreground flex flex-col justify-between overflow-hidden">
          <div className="absolute inset-0 pitch-stripes opacity-25 pointer-events-none" />
          <div className="relative z-10">
            <Link
              to="/"
              className="inline-flex items-center gap-2 font-bold text-xl text-white mb-8"
            >
              <img
                src="/cr72.png"
                alt="SportHub"
                className="size-8 object-contain"
              />
              SportHub
            </Link>
            <h1 className="text-3xl font-extrabold tracking-tight sm:text-4xl leading-tight mb-4">
              Trở lại sân chơi của bạn.
            </h1>
            <p className="text-sm opacity-90 leading-relaxed max-w-sm">
              Thể thao kết nối những người tuyệt vời. Cùng SportHub, mỗi trận
              đấu là một câu chuyện mới.
            </p>
          </div>

          <div className="relative z-10 mt-12 pt-6 border-t border-white/20 flex items-center justify-between text-xs">
            <div className="bg-white/10 backdrop-blur rounded-lg px-3 py-2 border border-white/20">
              <span className="font-semibold block text-white">
                Better Players
              </span>
              <span className="text-white/80">A Healthier You</span>
            </div>
            <div className="flex gap-2 text-[10px] font-mono tracking-widest text-white/80 uppercase">
              <span>SÂN TỐT</span> • <span>CỘNG ĐỒNG THẬT</span>
            </div>
          </div>
        </div>

        {/* Right Form Card */}
        <div className="p-8 sm:p-10 flex flex-col justify-center">
          <div className="mb-6">
            <h2 className="text-2xl font-bold tracking-tight text-foreground">
              Chào mừng trở lại
            </h2>
            <p className="text-xs text-muted-foreground mt-1">
              Đăng nhập để tiếp tục hành trình thể thao cùng SportHub.
            </p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-1.5">
              <Label htmlFor="username" className="text-xs font-semibold">
                Tài khoản
              </Label>
              <div className="relative">
                <Input
                  id="username"
                  type="text"
                  placeholder="Nhập tài khoản"
                  className="bg-background text-sm"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  required
                />
              </div>
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <Label htmlFor="password" className="text-xs font-semibold">
                  Mật khẩu
                </Label>
                <a
                  href="#"
                  onClick={handleForgotPassword}
                  className="text-xs text-primary font-medium hover:underline"
                >
                  Quên mật khẩu?
                </a>
              </div>
              <div className="relative">
                <Input
                  id="password"
                  type={showPassword ? "text" : "password"}
                  placeholder="Nhập mật khẩu"
                  className="bg-background text-sm pr-9"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                />
                <button
                  type="button"
                  onClick={() => setShowPassword(!showPassword)}
                  className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground cursor-pointer"
                >
                  {showPassword ? (
                    <EyeOff className="size-4" />
                  ) : (
                    <Eye className="size-4" />
                  )}
                </button>
              </div>
            </div>

            <Button
              type="submit"
              disabled={isSubmitting}
              className="w-full font-bold"
            >
              {isSubmitting ? (
                <>
                  <Loader2 className="mr-2 size-4 animate-spin" />
                  Đang đăng nhập...
                </>
              ) : (
                "Đăng nhập"
              )}
            </Button>
          </form>
          <div className="my-4 flex items-center gap-3 text-xs text-muted-foreground">
            <span className="h-px flex-1 bg-border" />
            Hoặc tiếp tục với
            <span className="h-px flex-1 bg-border" />
          </div>
          <GoogleSignIn onSuccess={(data) => finishLogin(data, navigate)} />

          <p className="mt-6 text-center text-xs text-muted-foreground">
            Chưa có tài khoản?{" "}
            <Link
              to="/register"
              className="font-bold text-primary hover:underline"
            >
              Đăng ký
            </Link>
          </p>
        </div>
      </div>
    </div>
  );
}
