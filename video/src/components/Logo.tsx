import type React from 'react';
import {c} from '../theme';

/** The Solake mark: viewfinder corners around a record dot on a saffron tile (matches the launcher icon). */
export const LogoMark: React.FC<{readonly size: number}> = ({size}) => (
	<div
		style={{
			width: size,
			height: size,
			borderRadius: size * 0.26,
			background: c.saffron,
			display: 'grid',
			placeItems: 'center',
			boxShadow: `0 ${size * 0.15}px ${size * 0.5}px rgba(234,88,12,0.35)`,
		}}
	>
		<svg width={size * 0.6} height={size * 0.6} viewBox="0 0 24 24" fill="none" stroke="white" strokeWidth={2.2} strokeLinecap="round">
			<path d="M3 8V5a2 2 0 0 1 2-2h3M16 3h3a2 2 0 0 1 2 2v3M21 16v3a2 2 0 0 1-2 2h-3M8 21H5a2 2 0 0 1-2-2v-3" />
			<circle cx="12" cy="12" r="3.2" fill="white" stroke="none" />
		</svg>
	</div>
);
