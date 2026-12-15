import type React from 'react';
import {AbsoluteFill, Easing, interpolate, spring, useCurrentFrame, useVideoConfig} from 'remotion';
import {c, ease, mono, sans} from '../theme';

/** Dark stage with a slow saffron glow and a faint grid. */
export const Stage: React.FC<{readonly children?: React.ReactNode; readonly glowX?: number; readonly glowY?: number}> = ({
	children,
	glowX = 70,
	glowY = 30,
}) => {
	const frame = useCurrentFrame();
	return (
		<AbsoluteFill style={{backgroundColor: c.bg, fontFamily: sans, color: c.fg, overflow: 'hidden'}}>
			<AbsoluteFill
				style={{
					background: `radial-gradient(1100px 800px at ${glowX + Math.sin(frame / 90) * 3}% ${glowY + Math.cos(frame / 110) * 3}%, rgba(234,88,12,0.20), transparent 70%)`,
				}}
			/>
			<AbsoluteFill
				style={{
					backgroundImage:
						'linear-gradient(rgba(255,255,255,0.035) 1px, transparent 1px), linear-gradient(90deg, rgba(255,255,255,0.035) 1px, transparent 1px)',
					backgroundSize: '80px 80px',
					maskImage: 'radial-gradient(ellipse at center, black 30%, transparent 80%)',
				}}
			/>
			{children}
		</AbsoluteFill>
	);
};

/** Fades and lifts its children in at [delay] frames. */
export const Reveal: React.FC<{
	readonly delay?: number;
	readonly children: React.ReactNode;
	readonly style?: React.CSSProperties;
	readonly distance?: number;
}> = ({delay = 0, children, style, distance = 40}) => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const p = spring({frame: frame - delay, fps, config: {damping: 200}, durationInFrames: 22});
	return (
		<div
			style={{
				opacity: p,
				translate: `0px ${interpolate(p, [0, 1], [distance, 0])}px`,
				filter: `blur(${interpolate(p, [0, 1], [8, 0])}px)`,
				...style,
			}}
		>
			{children}
		</div>
	);
};

export const Eyebrow: React.FC<{readonly children: React.ReactNode; readonly color?: string}> = ({children, color = c.amber}) => (
	<div style={{fontFamily: mono, fontSize: 26, letterSpacing: '0.22em', textTransform: 'uppercase', color}}>{children}</div>
);

export const Pill: React.FC<{readonly children: React.ReactNode; readonly color?: string; readonly style?: React.CSSProperties}> = ({
	children,
	color = c.amber,
	style,
}) => (
	<div
		style={{
			display: 'inline-flex',
			alignItems: 'center',
			gap: 12,
			padding: '10px 22px',
			borderRadius: 999,
			fontSize: 28,
			fontWeight: 600,
			color,
			background: `${color}1F`,
			border: `1.5px solid ${color}55`,
			...style,
		}}
	>
		{children}
	</div>
);

export const Card: React.FC<{readonly children: React.ReactNode; readonly style?: React.CSSProperties}> = ({children, style}) => (
	<div
		style={{
			background: `linear-gradient(180deg, ${c.cardTop}, ${c.card})`,
			border: `1.5px solid ${c.border}`,
			borderRadius: 28,
			padding: 36,
			...style,
		}}
	>
		{children}
	</div>
);

/** 0→1 over [from, to] frames with the house easing. */
export const useProgress = (from: number, to: number) => {
	const frame = useCurrentFrame();
	return interpolate(frame, [from, to], [0, 1], {
		extrapolateLeft: 'clamp',
		extrapolateRight: 'clamp',
		easing: Easing.bezier(...ease),
	});
};
