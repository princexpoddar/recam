import type React from 'react';

export type Pose = {
	/** Arm elevation from hanging down, degrees (0 = down, 90 = horizontal, 180 = straight up). */
	leftArm: number;
	rightArm: number;
	/** Hip centre in the figure's own box, 0..1. */
	x: number;
	lift?: number;
};

export type Joints = Record<'head' | 'neck' | 'ls' | 'rs' | 'le' | 're' | 'lw' | 'rw' | 'lh' | 'rh' | 'lk' | 'rk' | 'la' | 'ra', [number, number]>;

/** Joint positions in a unit box (y down) for a person ~0.8 of the box tall. */
export const joints = (p: Pose): Joints => {
	const hipY = 0.58 - (p.lift ?? 0);
	const hx = p.x;
	const torso = 0.25;
	const sh = 0.085;
	const up = 0.14;
	const fo = 0.13;
	const arm = (side: number, deg: number): [[number, number], [number, number]] => {
		const r = (deg * Math.PI) / 180;
		const dx = Math.sin(r) * side;
		const dy = Math.cos(r);
		const s: [number, number] = [hx + side * sh, hipY - torso];
		const e: [number, number] = [s[0] + dx * up, s[1] + dy * up];
		const r2 = ((deg + 12) * Math.PI) / 180;
		return [e, [e[0] + Math.sin(r2) * side * fo, e[1] + Math.cos(r2) * fo]];
	};
	const [le, lw] = arm(-1, p.leftArm);
	const [re, rw] = arm(1, p.rightArm);
	return {
		head: [hx, hipY - torso - 0.085],
		neck: [hx, hipY - torso],
		ls: [hx - sh, hipY - torso],
		rs: [hx + sh, hipY - torso],
		le,
		re,
		lw,
		rw,
		lh: [hx - 0.06, hipY],
		rh: [hx + 0.06, hipY],
		lk: [hx - 0.08, hipY + 0.17],
		rk: [hx + 0.08, hipY + 0.17],
		la: [hx - 0.09, hipY + 0.34],
		ra: [hx + 0.09, hipY + 0.34],
	};
};

const bones: [keyof Joints, keyof Joints][] = [
	['ls', 'rs'],
	['ls', 'lh'],
	['rs', 'rh'],
	['lh', 'rh'],
	['ls', 'le'],
	['le', 'lw'],
	['rs', 're'],
	['re', 'rw'],
	['lh', 'lk'],
	['lk', 'la'],
	['rh', 'rk'],
	['rk', 'ra'],
];

/** Draws a pose into a width×height SVG group. */
export const StickFigure: React.FC<{
	readonly pose: Pose;
	readonly width: number;
	readonly height: number;
	readonly color: string;
	readonly stroke?: number;
	readonly opacity?: number;
}> = ({pose, width, height, color, stroke = 10, opacity = 1}) => {
	const j = joints(pose);
	const P = (k: keyof Joints) => [j[k][0] * width, j[k][1] * height] as const;
	return (
		<g opacity={opacity}>
			{bones.map(([a, b]) => {
				const [x1, y1] = P(a);
				const [x2, y2] = P(b);
				return <line key={`${a}${b}`} x1={x1} y1={y1} x2={x2} y2={y2} stroke={color} strokeWidth={stroke} strokeLinecap="round" />;
			})}
			<circle cx={P('head')[0]} cy={P('head')[1]} r={height * 0.055} fill="#9AA3AD" />
			{(['lw', 'rw', 'la', 'ra'] as const).map((k) => (
				<circle key={k} cx={P(k)[0]} cy={P(k)[1]} r={stroke * 0.75} fill="white" />
			))}
		</g>
	);
};

/** A dance: arms sweeping up and down with a sway. */
export const dancePose = (t: number, reach = 175, x = 0.5): Pose => {
	const w = (period: number, phase = 0) => (1 - Math.cos((2 * Math.PI * (t + phase)) / period)) / 2;
	return {leftArm: 20 + (reach - 20) * w(2.4), rightArm: 20 + (reach - 20) * w(2.4, 0.35), x: x + 0.05 * Math.sin((2 * Math.PI * t) / 3.2)};
};
