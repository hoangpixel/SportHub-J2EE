import { useState, useRef, useEffect } from 'react';
import { Button } from '@/components/ui/button';
import { Crop } from 'lucide-react';

export default function ImageCropper({ file, onCrop, onCancel }) {
  const [imageSrc, setImageSrc] = useState(null);
  const [position, setPosition] = useState({ x: 0, y: 0 });
  const [dragging, setDragging] = useState(false);
  const dragStart = useRef({ x: 0, y: 0 });
  const containerRef = useRef(null);
  const imageRef = useRef(null);

  useEffect(() => {
    if (file) {
      const url = URL.createObjectURL(file);
      setImageSrc(url);
      return () => URL.revokeObjectURL(url);
    }
  }, [file]);

  const handleMouseDown = (e) => {
    setDragging(true);
    dragStart.current = { x: e.clientX - position.x, y: e.clientY - position.y };
  };

  const handleMouseMove = (e) => {
    if (!dragging) return;
    setPosition({
      x: e.clientX - dragStart.current.x,
      y: e.clientY - dragStart.current.y,
    });
  };

  const handleMouseUp = () => setDragging(false);

  const handleImageLoad = (e) => {
    const { naturalWidth, naturalHeight } = e.target;
    const containerRatio = 16 / 9;
    const imgRatio = naturalWidth / naturalHeight;
    if (imgRatio > containerRatio) {
      e.target.style.height = '100%';
      e.target.style.width = 'auto';
    } else {
      e.target.style.width = '100%';
      e.target.style.height = 'auto';
    }
  };

  const handleCrop = () => {
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d');
    const image = imageRef.current;
    const container = containerRef.current;
    if (!image || !container) return;

    const canvasWidth = 1280;
    const canvasHeight = 720;
    canvas.width = canvasWidth;
    canvas.height = canvasHeight;

    const containerRect = container.getBoundingClientRect();
    const imageRect = image.getBoundingClientRect();

    const scaleX = image.naturalWidth / imageRect.width;
    const scaleY = image.naturalHeight / imageRect.height;

    const cropX = (containerRect.left - imageRect.left) * scaleX;
    const cropY = (containerRect.top - imageRect.top) * scaleY;
    const cropWidth = containerRect.width * scaleX;
    const cropHeight = containerRect.height * scaleY;

    ctx.drawImage(image, cropX, cropY, cropWidth, cropHeight, 0, 0, canvasWidth, canvasHeight);

    canvas.toBlob(
      (blob) => {
        if (blob) {
          const croppedFile = new File([blob], file.name, { type: 'image/jpeg' });
          onCrop(croppedFile, URL.createObjectURL(croppedFile));
        }
      },
      'image/jpeg',
      0.9,
    );
  };

  if (!imageSrc) return null;

  return (
    <div className="space-y-4 rounded-lg border bg-card p-4 shadow-sm">
      <div className="flex items-center gap-2 mb-2">
        <Crop className="size-5 text-primary" />
        <h3 className="font-semibold">Căn chỉnh ảnh (Kéo thả)</h3>
      </div>
      <div
        ref={containerRef}
        className="relative w-full aspect-video overflow-hidden rounded-md bg-black/10 cursor-move"
        onMouseDown={handleMouseDown}
        onMouseMove={handleMouseMove}
        onMouseUp={handleMouseUp}
        onMouseLeave={handleMouseUp}
      >
        <div className="absolute inset-0 pointer-events-none border-2 border-primary/50 z-10" />
        <img
          ref={imageRef}
          src={imageSrc}
          alt="Kéo để căn chỉnh"
          onLoad={handleImageLoad}
          className="absolute max-w-none pointer-events-none"
          style={{ transform: `Translate(${position.x}px, ${position.y}px)` }}
        />
      </div>
      <p className="text-xs text-muted-foreground">
        Kéo ảnh để chọn phần hiển thị đẹp nhất. Khung ảnh tự động khóa theo tỹ lệ 16:9.
      </p>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onCancel}>
          Hủy
        </Button>
        <Button type="button" onClick={handleCrop}>
          ép dụng cắt
        </Button>
      </div>
    </div>
  );
}
