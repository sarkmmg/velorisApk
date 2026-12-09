import React from 'react';

interface TeslaMediaLogoProps {
  className?: string;
}

export const TeslaMediaLogo: React.FC<TeslaMediaLogoProps> = ({ className = 'w-8 h-8' }) => {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox="0 0 512 512"
      className={className}
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="teslamedia_brand_g" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stopColor="#dc2626" />
          <stop offset="100%" stopColor="#be123c" />
        </linearGradient>
      </defs>
      <rect width="512" height="512" rx="112" fill="#09090b" />
      <rect x="96" y="96" width="320" height="320" rx="80" fill="url(#teslamedia_brand_g)" />
      <path
        d="M170 192h172c10 0 15 11 9 19L265 340c-5 8-17 8-22 0L161 211c-6-8-1-19 9-19z"
        fill="#ffffff"
      />
    </svg>
  );
};
