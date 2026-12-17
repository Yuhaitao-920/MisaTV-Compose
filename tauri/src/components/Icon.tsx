// 内联 SVG 图标（对齐 Compose 版 Icons.Filled.*，无额外依赖）。
import React from "react";

type P = { size?: number; color?: string; className?: string };
const mk = (d: React.ReactNode, vb = "0 0 24 24") =>
  function Icon({ size = 22, color = "currentColor", className }: P) {
    return <svg width={size} height={size} viewBox={vb} fill={color} className={className}>{d}</svg>;
  };

export const IHome = mk(<path d="M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z" />);
export const ISearch = mk(<path d="M15.5 14h-.79l-.28-.27A6.47 6.47 0 0016 9.5 6.5 6.5 0 109.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0A4.5 4.5 0 1115 9.5 4.5 4.5 0 019.5 14z" />);
export const ILive = mk(<path d="M21 6h-7.5l2.74-2.74-1.41-1.41L10.59 6H3a2 2 0 00-2 2v11a2 2 0 002 2h18a2 2 0 002-2V8a2 2 0 00-2-2zm0 13H3V8h18v11zM5 10v7h5v-7H5zm7 0v7h7v-7h-7z" />);
export const ILibrary = mk(<path d="M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7l-2-4H4l2.5 5H4v11h16V9h-2.5L20 4h-2zM6 18v-7h5v7H6zm7 0v-7h5v7h-5z" />);
export const IFeatures = mk(<path d="M20 4h-4l-1.5 2h-5L8 4H4a2 2 0 00-2 2v12a2 2 0 002 2h16a2 2 0 002-2V6a2 2 0 00-2-2zm-3 9h-3v3h-2v-3H9v-2h3V8h2v3h3v2z" />);
export const ISettings = mk(<path d="M19.14 12.94a7.5 7.5 0 000-1.88l2.03-1.58a.5.5 0 00.12-.64l-1.92-3.32a.5.5 0 00-.61-.22l-2.39.96a7.3 7.3 0 00-1.62-.94L14.42 2.2a.5.5 0 00-.5-.4h-3.84a.5.5 0 00-.5.4l-.36 2.1a7.3 7.3 0 00-1.62.94l-2.39-.96a.5.5 0 00-.61.22L2.68 8.84a.5.5 0 00.12.64l2.03 1.58a7.5 7.5 0 000 1.88l-2.03 1.58a.5.5 0 00-.12.64l1.92 3.32c.13.23.4.31.61.22l2.39-.96c.5.39 1.04.7 1.62.94l.36 2.1c.04.23.24.4.5.4h3.84c.26 0 .46-.17.5-.4l.36-2.1c.58-.24 1.12-.55 1.62-.94l2.39.96c.22.09.48.01.61-.22l1.92-3.32a.5.5 0 00-.12-.64l-2.01-1.58zM12 15.5a3.5 3.5 0 110-7 3.5 3.5 0 010 7z" />);
export const IBack = mk(<path d="M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z" />);
export const IPlay = mk(<path d="M8 5v14l11-7z" />);
export const IPause = mk(<path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z" />);
export const IAdd = mk(<path d="M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z" />);
export const IClose = mk(<path d="M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z" />);
export const IRefresh = mk(<path d="M17.65 6.35A8 8 0 104 12h2a6 6 0 1110.24 4.24l-2.12-2.12A3.5 3.5 0 1012 8.5v2l4-3.5-4-3.5v2a5.5 5.5 0 015.65.85z" />);
export const IStar = mk(<path d="M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z" />);
export const IStarBorder = mk(<path d="M22 9.24l-7.19-.62L12 2 9.19 8.62 2 9.24l5.46 4.73L5.82 21 12 17.27 18.18 21l-1.63-7.03L22 9.24zM12 15.4l-3.76 2.27 1-4.28-3.32-2.88 4.38-.38L12 6.1l1.71 4.04 4.38.38-3.32 2.88 1 4.28L12 15.4z" />);
export const ICheck = mk(<path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z" />);
export const IChevron = mk(<path d="M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z" />);
