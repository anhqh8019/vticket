import React from "react";
export function RefreshIcon(){return <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M3 11a9 9 0 0 1 15.4-6.4L21 7"/><path d="M21 3v4h-4"/><path d="M21 13a9 9 0 0 1-15.4 6.4L3 17"/><path d="M3 21v-4h4"/></svg>;}
export default function RefreshButton({label="Làm mới",className="",...props}){return <button {...props} type="button" className={`secondary refresh-button ${className}`} title={label} aria-label={label}><RefreshIcon/></button>;}
