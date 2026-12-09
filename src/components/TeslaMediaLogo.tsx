import React from 'react';

export const S3XY_DRIVE_LOGO_URL = '/assets/aistudio/1796853694038_49166326.jpg';

interface TeslaMediaLogoProps {
  className?: string;
}

export const TeslaMediaLogo: React.FC<TeslaMediaLogoProps> = ({ className = 'w-8 h-8' }) => {
  return (
    <span
      className={`inline-flex items-center justify-center overflow-hidden rounded-[22%] bg-[#07090D] ring-1 ring-white/15 shadow-sm shrink-0 ${className}`}
    >
      <img
        src={S3XY_DRIVE_LOGO_URL}
        alt="S3XY Drive logo"
        draggable={false}
        className="h-full w-full object-cover scale-[1.12]"
      />
    </span>
  );
};

interface S3xyDriveWordmarkProps {
  className?: string;
}

/**
 * Official S3XY Drive tri-tone wordmark:
 * "S3" in Tesla Crimson (#E82127), "XY" in Electric Cyan (#00D1FF), "Drive" in Ice White (#F4F6FA).
 */
export const S3xyDriveWordmark: React.FC<S3xyDriveWordmarkProps> = ({
  className = 'text-sm font-extrabold tracking-tight',
}) => {
  return (
    <span className={`inline-flex items-baseline whitespace-nowrap ${className}`}>
      <span style={{ color: '#E82127' }}>S3</span>
      <span style={{ color: '#00D1FF' }}>XY</span>
      <span className="ml-1" style={{ color: '#F4F6FA' }}>
        Drive
      </span>
    </span>
  );
};
