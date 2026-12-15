import {Video} from '@remotion/media';
import type React from 'react';
import {AbsoluteFill, Easing, interpolate, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import events from '../app-flow-events.json';
import {Eyebrow, Pill, Stage} from '../components/Common';
import {c, mono} from '../theme';

/** Source frames (30 fps) of public/app-flow.mp4, recorded by app/src/test/.../DemoRecording.kt. */
type Segment = {
	readonly name: string;
	readonly from: number;
	readonly to: number;
	readonly rate: number;
	readonly step: string;
	readonly title: string;
	readonly sub: string;
	/** Zoom into the viewfinder. */
	readonly focus?: boolean;
	readonly chip?: {readonly text: string; readonly at: number; readonly color?: string};
};

export const segments: Segment[] = [
	{name: 'Home', from: 0, to: 137, rate: 1.15, step: '01', title: 'Pick what you’re filming', sub: 'Six shot profiles, each with its own framing rules.'},
	{name: 'Pre-flight', from: 137, to: 306, rate: 1.6, step: '02', title: 'Pre-flight checks', sub: 'Battery, storage, Do Not Disturb, stability, level, lens.'},
	{name: 'Setup', from: 306, to: 412, rate: 1.6, step: '03', title: 'Set the shot', sub: 'Orientation, how level, and shot options.'},
	{
		name: 'Rehearsal',
		from: 412,
		to: 626,
		rate: 1.1,
		step: '04',
		title: 'Rehearse once',
		sub: 'Solake tracks your whole routine, even the hands that leave the frame.',
		focus: true,
		chip: {text: 'Reach envelope · live', at: 470},
	},
	{
		name: 'Plan',
		from: 626,
		to: 772,
		rate: 1.5,
		step: '05',
		title: 'It plans the framing',
		sub: 'Zoom, distance and start mark, solved from the rehearsal.',
		focus: true,
		chip: {text: '“Zooming out.”', at: 633},
	},
	{
		name: 'Verify',
		from: 772,
		to: 945,
		rate: 1.5,
		step: '06',
		title: 'Then checks its own plan',
		sub: 'A second pass didn’t fit, so it corrected itself.',
		focus: true,
		chip: {text: '“Step back about half a step.”', at: 772},
	},
	{name: 'Ready', from: 945, to: 1046, rate: 2.2, step: '07', title: 'Verified. Ready.', sub: 'Every move now stays in the shot.', chip: {text: '✓ Framing verified', at: 945, color: c.success}},
	{name: 'Countdown', from: 1046, to: 1150, rate: 1.2, step: '08', title: 'Hands-free start', sub: 'Thumbs-up, voice or the button, then a countdown.'},
	{
		name: 'Recording',
		from: 1150,
		to: 1476,
		rate: 1.5,
		step: '09',
		title: 'Supervises every frame',
		sub: 'Silent while the music plays. Nothing is missed.',
		focus: true,
		chip: {text: '● Hand left the frame · 0:04', at: 1280, color: c.danger},
	},
	{
		name: 'Review',
		from: 1476,
		to: 1840,
		rate: 1.25,
		step: '10',
		title: 'Instant, honest review',
		sub: 'Verdict against the rules, scores, and the exact moment to fix.',
		chip: {text: 'Caught a 0.5 s slip at 0:04', at: 1500},
	},
];

const lengthOf = (s: Segment) => Math.round((s.to - s.from) / s.rate);
export const appFlowFrames = segments.reduce((n, s) => n + lengthOf(s), 0);
const starts = segments.reduce<number[]>((acc, s, i) => [...acc, i === 0 ? 0 : acc[i - 1] + lengthOf(segments[i - 1])], []);

/** Maps a source frame to its frame in this scene. */
export const toOut = (src: number) => {
	const i = segments.findIndex((s) => src >= s.from && src < s.to);
	return i < 0 ? -1 : starts[i] + (src - segments[i].from) / segments[i].rate;
};

const taps = (events as {frame: number; type: string; x?: number; y?: number}[]).filter((e) => e.type === 'tap');

const PHONE_H = 960;
const SCREEN_W = Math.round(((PHONE_H - 28) * 900) / 2004);
const PHONE_W = SCREEN_W + 28;

const Ripple: React.FC<{readonly x: number; readonly y: number}> = ({x, y}) => {
	const frame = useCurrentFrame();
	const p = interpolate(frame, [0, 18], [0, 1], {extrapolateRight: 'clamp'});
	return (
		<div
			style={{
				position: 'absolute',
				left: x - 45,
				top: y - 45,
				width: 90,
				height: 90,
				borderRadius: 45,
				background: 'rgba(24,24,27,0.18)',
				border: '3px solid rgba(24,24,27,0.35)',
				scale: `${interpolate(p, [0, 1], [0.4, 1.3])}`,
				opacity: interpolate(p, [0, 0.2, 1], [0, 1, 0]),
			}}
		/>
	);
};

const Phone: React.FC = () => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	// Zoom toward the viewfinder (upper half of the screen) during the focus segments.
	const focus = segments.map((s, i) => (s.focus ? [starts[i], starts[i] + lengthOf(s)] : null)).filter(Boolean) as number[][];
	let z = 0;
	for (const [a, b] of focus) {
		z = Math.max(z, interpolate(frame, [a - 6, a + 14, b - 14, b + 6], [0, 1, 1, 0], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.bezier(0.45, 0, 0.55, 1)}));
	}
	const enter = spring({frame, fps, config: {damping: 200}, durationInFrames: 30});
	return (
		<div
			style={{
				width: PHONE_W,
				height: PHONE_H,
				borderRadius: 66,
				background: '#18181B',
				padding: 14,
				boxShadow: '0 40px 120px rgba(0,0,0,0.6), 0 0 0 2px #3F3F46',
				scale: `${interpolate(z, [0, 1], [1, 1.32]) * interpolate(enter, [0, 1], [0.9, 1])}`,
				translate: `0px ${interpolate(z, [0, 1], [0, 150]) + interpolate(enter, [0, 1], [80, 0])}px`,
				opacity: enter,
			}}
		>
			<div style={{width: SCREEN_W, height: PHONE_H - 28, borderRadius: 52, overflow: 'hidden', position: 'relative', background: '#FAF9F7'}}>
				{segments.map((s, i) => (
					<Sequence key={s.name} name={s.name} from={starts[i]} durationInFrames={lengthOf(s)} layout="none">
						<Video src={staticFile('app-flow.mp4')} trimBefore={s.from} playbackRate={s.rate} muted style={{width: SCREEN_W, height: PHONE_H - 28, objectFit: 'cover'}} />
					</Sequence>
				))}
				{taps.map((t) => {
					const at = toOut(t.frame);
					if (at < 0) return null;
					return (
						<Sequence key={`tap${t.frame}`} from={Math.round(at)} durationInFrames={20} layout="none">
							<Ripple x={(t.x ?? 0) * SCREEN_W} y={(t.y ?? 0) * (PHONE_H - 28)} />
						</Sequence>
					);
				})}
			</div>
		</div>
	);
};

const Callout: React.FC<{readonly s: Segment; readonly length: number}> = ({s, length}) => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const p = spring({frame, fps, config: {damping: 200}, durationInFrames: 18});
	const out = interpolate(frame, [length - 8, length], [1, 0], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
	const chipAt = s.chip ? (s.chip.at - s.from) / s.rate : 0;
	const chip = spring({frame: frame - chipAt, fps, config: {damping: 14, stiffness: 160}});
	return (
		<div style={{opacity: p * out, translate: `${interpolate(p, [0, 1], [40, 0])}px 0px`, display: 'flex', flexDirection: 'column', gap: 26}}>
			<div style={{fontFamily: mono, fontSize: 30, color: c.amber, letterSpacing: '0.1em'}}>{s.step} / 10</div>
			<div style={{fontSize: 96, fontWeight: 800, letterSpacing: '-0.04em', lineHeight: 1.02}}>{s.title}</div>
			<div style={{fontSize: 42, color: c.muted, lineHeight: 1.35, maxWidth: 820}}>{s.sub}</div>
			{s.chip ? (
				<div style={{opacity: frame >= chipAt ? chip : 0, scale: `${interpolate(chip, [0, 1], [0.8, 1])}`, transformOrigin: 'left center', marginTop: 10}}>
					<Pill color={s.chip.color ?? c.amber} style={{fontSize: 36, padding: '14px 28px'}}>
						{s.chip.text}
					</Pill>
				</div>
			) : null}
		</div>
	);
};

const Progress: React.FC = () => {
	const frame = useCurrentFrame();
	return (
		<div style={{position: 'absolute', left: 870, right: 150, bottom: 110, display: 'flex', gap: 8}}>
			{segments.map((s, i) => {
				const p = interpolate(frame, [starts[i], starts[i] + lengthOf(s)], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
				return (
					<div key={s.name} style={{flex: lengthOf(s), height: 6, borderRadius: 3, background: '#27272A', overflow: 'hidden'}}>
						<div style={{width: `${p * 100}%`, height: '100%', background: c.amber}} />
					</div>
				);
			})}
		</div>
	);
};

export const AppFlow: React.FC = () => (
	<Stage glowX={30} glowY={50}>
		<AbsoluteFill style={{flexDirection: 'row', alignItems: 'center', paddingLeft: 230, gap: 170}}>
			<Phone />
			<div style={{position: 'relative', width: 900, height: 520}}>
				<div style={{position: 'absolute', top: -120}}>
					<Eyebrow>Solake · live app</Eyebrow>
				</div>
				{segments.map((s, i) => (
					<Sequence key={s.name} name={`${s.name} callout`} from={starts[i]} durationInFrames={lengthOf(s)} layout="none">
						<div style={{position: 'absolute', top: 0}}>
							<Callout s={s} length={lengthOf(s)} />
						</div>
					</Sequence>
				))}
			</div>
		</AbsoluteFill>
		<Progress />
	</Stage>
);
