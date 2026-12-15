import type React from 'react';
import {AbsoluteFill, interpolate, useCurrentFrame, useVideoConfig} from 'remotion';
import {Eyebrow, Pill, Reveal, Stage, useProgress} from '../components/Common';
import {dancePose, joints, StickFigure} from '../components/StickFigure';
import {c, mono} from '../theme';

const W = 500;
const H = 820;
const BOX = 1000; // drawing area
const ORIGIN = {x: (BOX - W) / 2, y: 120};
const FIG = {w: W * 1.4, h: H * 1.4, dx: -W * 0.2, dy: -H * 0.3};

const DANCE_END = 150;

const toPx = (p: [number, number]) => [ORIGIN.x + FIG.dx + p[0] * FIG.w, ORIGIN.y + FIG.dy + p[1] * FIG.h] as const;

const Diagram: React.FC = () => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const f = Math.min(frame, DANCE_END);
	const pose = dancePose(f / fps, 178);
	// Every extremity the performance reached so far.
	const samples: {x: number; y: number; out: boolean}[] = [];
	for (let k = 0; k <= f; k += 3) {
		const j = joints(dancePose(k / fps, 178));
		for (const key of ['lw', 'rw', 'la', 'ra', 'head'] as const) {
			const [x, y] = toPx(j[key]);
			samples.push({x, y, out: y < ORIGIN.y || y > ORIGIN.y + H || x < ORIGIN.x || x > ORIGIN.x + W});
		}
	}
	const xs = samples.map((s) => s.x);
	const ys = samples.map((s) => s.y);
	const env = {x0: Math.min(...xs) - 26, x1: Math.max(...xs) + 26, y0: Math.min(...ys) - 40, y1: Math.max(...ys) + 30};
	// Solve: the frame grows (zoom out) about its centre to hold the envelope with margins, keeping 9:16.
	const solve = interpolate(frame, [DANCE_END + 10, DANCE_END + 55], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
	const needH = Math.max(env.y1 - env.y0, ((env.x1 - env.x0) * H) / W);
	const k = needH / H;
	const cx = (env.x0 + env.x1) / 2;
	const cy = (env.y0 + env.y1) / 2;
	const target = {w: W * k, h: H * k, x: cx - (W * k) / 2, y: cy - (H * k) / 2};
	const fr = {
		x: interpolate(solve, [0, 1], [ORIGIN.x, target.x]),
		y: interpolate(solve, [0, 1], [ORIGIN.y, target.y]),
		w: interpolate(solve, [0, 1], [W, target.w]),
		h: interpolate(solve, [0, 1], [H, target.h]),
	};
	const fits = solve >= 1;
	const envIn = useProgress(40, 70);
	// Scale the whole diagram so the solved frame stays on screen.
	const fit = interpolate(solve, [0, 1], [1, 0.82]);
	return (
		<svg width={BOX} height={1080} viewBox={`0 0 ${BOX} 1080`} style={{overflow: 'visible'}}>
			<g style={{transformOrigin: '500px 540px', scale: `${fit}`}}>
				<rect x={ORIGIN.x} y={ORIGIN.y} width={W} height={H} rx={30} fill="#1E2126" opacity={1 - solve * 0.3} />
				<g transform={`translate(${ORIGIN.x + FIG.dx}, ${ORIGIN.y + FIG.dy})`}>
					<StickFigure pose={pose} width={FIG.w} height={FIG.h} color={c.amber} stroke={13} />
				</g>
				{samples.map((s, i) => (
					<circle key={i} cx={s.x} cy={s.y} r={s.out ? 5 : 4} fill={s.out ? 'none' : c.amber} stroke={s.out ? '#FDBA74' : 'none'} strokeWidth={2} opacity={0.55} />
				))}
				<rect
					x={env.x0}
					y={env.y0}
					width={env.x1 - env.x0}
					height={env.y1 - env.y0}
					rx={20}
					fill="rgba(251,146,60,0.06)"
					stroke={c.amber}
					strokeWidth={3}
					strokeDasharray="14 12"
					opacity={envIn}
				/>
				<rect x={fr.x} y={fr.y} width={fr.w} height={fr.h} rx={30 * (fr.w / W)} fill="none" stroke={fits ? c.success : '#52525B'} strokeWidth={fits ? 6 : 4} />
				{!fits ? <rect x={ORIGIN.x} y={ORIGIN.y - 5} width={W} height={10} rx={5} fill={c.danger} opacity={frame % 30 < 18 && frame > 30 ? 0.9 : 0} /> : null}
			</g>
		</svg>
	);
};

export const RehearsalIdea: React.FC = () => {
	const frame = useCurrentFrame();
	const solved = frame > 205;
	return (
		<Stage glowX={72} glowY={45}>
			<AbsoluteFill style={{flexDirection: 'row', alignItems: 'center', paddingLeft: 150, gap: 40}}>
				<div style={{width: 760, display: 'flex', flexDirection: 'column', gap: 30}}>
					<Reveal>
						<Eyebrow>The core idea · Rehearsal mode</Eyebrow>
					</Reveal>
					<Reveal delay={6}>
						<div style={{fontSize: 92, fontWeight: 800, letterSpacing: '-0.04em', lineHeight: 1.02}}>Rehearse once. Framed for the whole take.</div>
					</Reveal>
					<Reveal delay={30}>
						<div style={{fontSize: 38, color: c.muted, lineHeight: 1.4}}>
							Solake tracks 33 body points through a dry run, <span style={{color: c.fg}}>extrapolates the limbs that leave the frame</span>, and
							solves zoom, distance and start mark so every move stays in.
						</div>
					</Reveal>
					<div style={{display: 'flex', gap: 14, flexWrap: 'wrap', minHeight: 64}}>
						{solved ? (
							<>
								<Reveal delay={206}>
									<Pill color={c.success}>✓ 100% in frame</Pill>
								</Reveal>
								<Reveal delay={214}>
									<Pill style={{fontFamily: mono}}>“Step back about a metre”</Pill>
								</Reveal>
							</>
						) : frame > 60 ? (
							<Reveal delay={60}>
								<Pill>Measuring the space your performance needs…</Pill>
							</Reveal>
						) : null}
					</div>
				</div>
				<Diagram />
			</AbsoluteFill>
		</Stage>
	);
};
