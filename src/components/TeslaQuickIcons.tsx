import React from 'react';

interface IconProps {
  className?: string;
}

/** Sleek Tesla fastback side-profile car silhouette with open front hood (Frunk). */
export const TeslaFrunkIcon: React.FC<IconProps> = ({ className = 'w-5 h-5' }) => (
  <svg
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeLinecap="round"
    strokeLinejoin="round"
    className={className}
    aria-hidden="true"
  >
    {/* Open front hood hinged upward from windshield cowl */}
    <path d="M8.9 11.0L3.1 6.0" strokeWidth="1.75" />
    {/* Subtle upward open-hood cue */}
    <path d="M3.6 4.3L5.0 3.4L6.0 4.8" strokeWidth="1.35" opacity="0.72" />
    {/* Sleek Tesla fastback side silhouette */}
    <path
      d="M3.8 16.1H2.2C1.7 13.5 2.4 12.4 3.4 12.0L8.9 11.0C11.0 7.4 13.4 6.5 16.6 6.7C19.0 7.0 20.9 9.4 22.3 11.5C22.8 14.2 22.3 15.2 21.6 16.1H20.2"
      strokeWidth="1.75"
    />
    {/* Rocker sill between wheels */}
    <path d="M8.6 16.1H15.4" strokeWidth="1.75" />
    {/* Side window beltline */}
    <path d="M10.3 11.0H19.7" strokeWidth="1.35" opacity="0.65" />
    {/* Hollow sporty wheels + hub centers */}
    <circle cx="6.2" cy="16.1" r="2.25" strokeWidth="1.75" />
    <circle cx="17.8" cy="16.1" r="2.25" strokeWidth="1.75" />
    <circle cx="6.2" cy="16.1" r="0.6" fill="currentColor" stroke="none" />
    <circle cx="17.8" cy="16.1" r="0.6" fill="currentColor" stroke="none" />
  </svg>
);

/** Sleek Tesla fastback side-profile car silhouette with open rear liftgate (Trunk). */
export const TeslaTrunkIcon: React.FC<IconProps> = ({ className = 'w-5 h-5' }) => (
  <svg
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeLinecap="round"
    strokeLinejoin="round"
    className={className}
    aria-hidden="true"
  >
    {/* Sleek Tesla fastback side silhouette (closed front hood, open rear liftgate) */}
    <path
      d="M3.8 16.1H2.2C1.5 13.5 2.4 12.2 3.4 11.8C6.0 11.1 7.2 10.9 8.6 10.8C10.8 7.4 13.2 6.5 16.1 6.7"
      strokeWidth="1.75"
    />
    {/* Rear cargo sill & bumper */}
    <path
      d="M18.0 11.3L21.8 11.8C22.6 14.2 22.2 15.2 21.6 16.1H20.2"
      strokeWidth="1.75"
    />
    {/* Open rear hatchback liftgate hinged upward from rear roofline */}
    <path d="M16.1 6.7L22.1 4.1" strokeWidth="1.75" />
    {/* Subtle upward open-tailgate cue */}
    <path d="M18.7 3.4L20.4 2.7L21.1 4.1" strokeWidth="1.35" opacity="0.72" />
    {/* Rocker sill between wheels */}
    <path d="M8.6 16.1H15.4" strokeWidth="1.75" />
    {/* Side window beltline */}
    <path d="M10.1 11.0H17.5" strokeWidth="1.35" opacity="0.65" />
    {/* Hollow sporty wheels + hub centers */}
    <circle cx="6.2" cy="16.1" r="2.25" strokeWidth="1.75" />
    <circle cx="17.8" cy="16.1" r="2.25" strokeWidth="1.75" />
    <circle cx="6.2" cy="16.1" r="0.6" fill="currentColor" stroke="none" />
    <circle cx="17.8" cy="16.1" r="0.6" fill="currentColor" stroke="none" />
  </svg>
);
