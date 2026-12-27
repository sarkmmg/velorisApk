import React, { useEffect, useState } from 'react';
import { TeslaModelId } from '../lib/teslaProtocol';
import {
  applyAutomotivePaintToBuffer,
  PAINT_CURVES,
  VehiclePaintViewProfile,
} from '../lib/vehiclePaintEngine';

interface PaintedVehicleCanvasProps {
  src: string;
  alt: string;
  paintId: string;
  modelId: TeslaModelId;
  profile: VehiclePaintViewProfile;
  className?: string;
  style?: React.CSSProperties;
}

// In-memory LRU cache of shaded data URLs so switching paints/models is instant (<2ms)
const shadedUrlCache = new Map<string, string>();
const MAX_CACHE_ENTRIES = 36;

function renderShadedDataUrl(
  img: HTMLImageElement,
  paintId: string,
  modelId: TeslaModelId,
  profile: VehiclePaintViewProfile
): string | null {
  try {
    const maxDim = 768;
    const scale = Math.min(1, maxDim / Math.max(img.naturalWidth || 1, img.naturalHeight || 1));
    const width = Math.max(1, Math.round((img.naturalWidth || 640) * scale));
    const height = Math.max(1, Math.round((img.naturalHeight || 360) * scale));

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return null;

    ctx.drawImage(img, 0, 0, width, height);
    const imageData = ctx.getImageData(0, 0, width, height);
    applyAutomotivePaintToBuffer(imageData.data, width, height, paintId, modelId, profile);
    ctx.putImageData(imageData, 0, 0);
    return canvas.toDataURL('image/jpeg', 0.92);
  } catch {
    return null;
  }
}

export const PaintedVehicleCanvas: React.FC<PaintedVehicleCanvasProps> = ({
  src,
  alt,
  paintId,
  modelId,
  profile,
  className = '',
  style,
}) => {
  const needsShading = Boolean(PAINT_CURVES[paintId]);
  const cacheKey = `${src}|${paintId}|${modelId}|${profile}`;

  const [resolvedSrc, setResolvedSrc] = useState<string>(() => {
    if (!needsShading) return src;
    return shadedUrlCache.get(cacheKey) ?? src;
  });

  useEffect(() => {
    if (!needsShading) {
      setResolvedSrc(src);
      return;
    }

    const cached = shadedUrlCache.get(cacheKey);
    if (cached) {
      setResolvedSrc(cached);
      return;
    }

    let cancelled = false;
    setResolvedSrc(src);
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.onload = () => {
      if (cancelled) return;
      const shaded = renderShadedDataUrl(img, paintId, modelId, profile);
      if (shaded && !cancelled) {
        if (shadedUrlCache.size >= MAX_CACHE_ENTRIES) {
          const oldestKey = shadedUrlCache.keys().next().value;
          if (oldestKey) shadedUrlCache.delete(oldestKey);
        }
        shadedUrlCache.set(cacheKey, shaded);
        setResolvedSrc(shaded);
      }
    };
    img.onerror = () => {
      if (!cancelled) setResolvedSrc(src);
    };
    img.src = src;

    return () => {
      cancelled = true;
    };
  }, [src, paintId, modelId, profile, needsShading, cacheKey]);

  return (
    <img
      src={resolvedSrc}
      alt={alt}
      referrerPolicy="no-referrer"
      draggable={false}
      className={className}
      style={style}
    />
  );
};
