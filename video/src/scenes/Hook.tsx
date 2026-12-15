import type React from 'react';
import {AbsoluteFill, interpolate, useCurrentFrame, useVideoConfig} from 'remotion';
import {Eyebrow, Pill, Reveal, Stage} from '../components/Common';
import {dancePose, joints, StickFigure, type Pose} from '../components/StickFigure';
import {c} from '../theme';

const W = 470;
const H = 836;
const M = 220; // room above the frame for the part of the body that leaves it

/** The figure is drawn larger than the frame, as if standing close to the phone. */
const FIG = {w: W * 1.4, h: H * 1.4, dx: -W * 0.2, dy: -H * 0.3};

const poseAt = (frame: number, fps: number): Pose => {
	const t = frame / fps;
	const dancing = interpolate(frame, [40, 70], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
	const d = dancePose(t - 40 / fps, 178, 0.5);
	return {leftArm: 10 + (d.leftArm - 10) * dancing, rightArm: 10 + (d.rightArm - 10) * dancing, x: 0.5 + (d.x - 0.5) * dancing};
};

const Preview: React.FC = () => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const pose = poseAt(Math.min(frame, 176), fps);
	const j = joints(pose);
	const topY = Math.min(j.lw[1], j.rw[1]) * FIG.h + FIG.dy;
	const out = topY < 0;
	const frozen = frame > 176;
	const flash = out ? 1 : 0;
	return (
		<div style={{position: 'relative', width: W, height: H + M, marginTop: -M}}>
			<svg width={W} height={H + M} style={{position: 'absolute', inset: 0, overflow: 'visible'}}>
				<defs>
					<clipPath id="frameClip">
						<rect x={0} y={M} width={W} height={H} rx={34} />
					</clipPath>
					<linearGradient id="room" x1="0" y1="0" x2="0" y2="1">
						<stop offset="0" stopColor="#3A3F47" />
						<stop offset="1" stopColor="#1E2126" />
					</linearGradient>
				</defs>
				<rect x={0} y={M} width={W} height={H} rx={34} fill="url(#room)" />
				<g transform={`translate(${FIG.dx}, ${M + FIG.dy})`}>
					<StickFigure pose={pose} width={FIG.w} height={FIG.h} color={c.amber} stroke={13} opacity={0.22} />
				</g>
				<g clipPath="url(#frameClip)">
					<g transform={`translate(${FIG.dx}, ${M + FIG.dy})`}>
						<StickFigure pose={pose} width={FIG.w} height={FIG.h} color={c.amber} stroke={13} />
					</g>
				</g>
				<rect
					x={0}
					y={M}
					width={W}
					height={H}
					rx={34}
					fill="none"
					stroke={out ? c.danger : '#3F3F46'}
					strokeWidth={out ? 6 : 3}
				/>
				{out ? <rect x={0} y={M - 4} width={W} height={10} rx={5} fill={c.danger} opacity={0.9} /> : null}
				{frozen ? <rect x={0} y={M} width={W} height={H} rx={34} fill="rgba(9,9,11,0.45)" /> : null}
			</svg>
			<div style={{position: 'absolute', top: M + 28, left: 28}}>
				{out ? (
					<Pill color={c.danger}>● Hand out of frame</Pill>
				) : frame < 40 ? (
					<Pill color={c.success}>✓ Preview looks good</Pill>
				) : (
					<Pill color={c.danger} style={{opacity: 0.0 + flash}}>
						REC
					</Pill>
				)}
			</div>
			{frozen ? (
				<div style={{position: 'absolute', top: M + H / 2 - 60, width: W, textAlign: 'center'}}>
					<Reveal delay={178}>
						<div style={{fontSize: 46, fontWeight: 700}}>Found at playback.</div>
						<div style={{fontSize: 30, color: c.muted, marginTop: 8}}>The light is gone. So is your energy.</div>
					</Reveal>
				</div>
			) : null}
		</div>
	);
};

const Line: React.FC<{readonly delay: number; readonly n: string; readonly text: string}> = ({delay, n, text}) => (
	<Reveal delay={delay} style={{display: 'flex', alignItems: 'baseline', gap: 28}}>
		<span style={{fontSize: 30, color: c.amber, fontWeight: 600, width: 52}}>{n}</span>
		<span style={{fontSize: 70, fontWeight: 700, letterSpacing: '-0.03em'}}>{text}</span>
	</Reveal>
);

export const Hook: React.FC = () => (
	<Stage glowX={25} glowY={60}>
		<AbsoluteFill style={{flexDirection: 'row', alignItems: 'center', padding: '0 150px', gap: 130}}>
			<Preview />
			<div style={{display: 'flex', flexDirection: 'column', gap: 34}}>
				<Reveal delay={4}>
					<Eyebrow>Filming yourself?</Eyebrow>
				</Reveal>
				<Line delay={16} n="01" text="The preview lies." />
				<Line delay={88} n="02" text="You can't see the screen." />
				<Line delay={150} n="03" text="You find out too late." />
			</div>
		</AbsoluteFill>
	</Stage>
);
