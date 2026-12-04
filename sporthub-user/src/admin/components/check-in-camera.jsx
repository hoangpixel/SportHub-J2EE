import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';

export default function CheckInCamera({ onCode, onClose }) {
  const videoRef = useRef(null);
  const [error, setError] = useState('');
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const video = videoRef.current;
    let active = true;
    let stream;
    let timer;
    const stop = () => {
      clearInterval(timer);
      stream?.getTracks().forEach((track) => track.stop());
      video.srcObject = null;
    };

    async function start() {
      if (!navigator.mediaDevices?.getUserMedia) {
        setError('Camera cần HTTPS hoặc localhost. Bạn có thể chọn booking từ danh sách.');
        return;
      }
      try {
        const { default: decode } = await import('jsqr');
        if (!active) return;
        stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' } },
          audio: false,
        });
        if (!active) {
          stop();
          return;
        }
        video.srcObject = stream;
        await video.play();
        if (!active) return;
        setReady(true);
        const canvas = document.createElement('canvas');
        const context = canvas.getContext('2d', { willReadFrequently: true });
        if (!context) throw new Error('Canvas unavailable');
        timer = setInterval(() => {
          if (video.readyState < 2 || !video.videoWidth) return;
          const scale = Math.min(1, 640 / Math.max(video.videoWidth, video.videoHeight));
          canvas.width = Math.max(1, Math.round(video.videoWidth * scale));
          canvas.height = Math.max(1, Math.round(video.videoHeight * scale));
          context.drawImage(video, 0, 0, canvas.width, canvas.height);
          const frame = context.getImageData(0, 0, canvas.width, canvas.height);
          const result = decode(frame.data, frame.width, frame.height, {
            inversionAttempts: 'dontInvert',
          });
          if (result) {
            stop();
            onCode(result.data);
          }
        }, 180);
      } catch {
        stop();
        if (active)
          setError(
            'Không mở được camera. Hãy kiểm tra quyền camera hoặc chọn booking từ danh sách.',
          );
      }
    }

    start();
    return () => {
      active = false;
      stop();
    };
  }, [onCode]);

  return (
    <div className="space-y-3">
      <video
        ref={videoRef}
        muted
        playsInline
        className={
          ready && !error ? 'aspect-video w-full rounded-xl bg-black object-contain' : 'hidden'
        }
        aria-label="Camera quét mã QR"
      />
      {error ? (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      ) : (
        <p role="status" className="text-sm text-muted-foreground">
          {ready ? 'Đưa mã QR của khách vào khung hình.' : 'Đang mở camera…'}
        </p>
      )}
      <Button variant="outline" onClick={onClose}>
        Dùng danh sách booking
      </Button>
    </div>
  );
}
