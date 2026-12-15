import type React from 'react';
import {AbsoluteFill, interpolate, useCurrentFrame} from 'remotion';
import {Eyebrow, Reveal, Stage, useProgress} from '../components/Common';
import {c, mono} from '../theme';

const Bar: React.FC<{
	readonly label: string;
	readonly value: number;
	readonly takes: string;
	readonly delay: number;
	readonly color: string;
	readonly bold?: boolean;
}> = ({label, value, takes, delay, color, bold}) => {
	const p = useProgress(delay, delay + 40);
	return (
		<Reveal delay={delay - 6} style={{display: 'grid', gridTemplateColumns: '520px 1fr 210px', alignItems: 'center', gap: 36}}>
			<div style={{fontSize: 40, fontWeight: bold ? 700 : 500, color: bold ? c.fg : c.muted}}>{label}</div>
			<div style={{height: 34, borderRadius: 17, background: '#27272A', overflow: 'hidden'}}>
				<div style={{height: '100%', width: `${value * p}%`, borderRadius: 17, background: color}} />
			</div>
			<div style={{textAlign: 'right'}}>
				<div style={{fontSize: 56, fontWeight: 800, fontVariantNumeric: 'tabular-nums', color: bold ? color : c.fg}}>{(value * p).toFixed(value % 1 ? 1 : 0)}%</div>
				<div style={{fontSize: 24, color: c.subtle, fontFamily: mono}}>{takes}</div>
			</div>
		</Reveal>
	);
};

export const Results: React.FC = () => {
	const frame = useCurrentFrame();
	return (
		<Stage glowX={80} glowY={75}>
			<AbsoluteFill style={{padding: '130px 160px', flexDirection: 'column', gap: 34}}>
				<Reveal>
					<Eyebrow>Results</Eyebrow>
				</Reveal>
				<Reveal delay={5}>
					<div style={{fontSize: 92, fontWeight: 800, letterSpacing: '-0.04em', lineHeight: 1.05}}>Time the performer stays in frame</div>
				</Reveal>
				<div style={{display: 'flex', flexDirection: 'column', gap: 44, marginTop: 40}}>
					<Bar label="Phone camera, framed from a still preview" value={61} takes="0 / 4 usable takes" delay={20} color="#52525B" />
					<Bar label="Live guidance only" value={90.4} takes="3 / 4 usable takes" delay={34} color="#A1A1AA" />
					<Bar label="Solake rehearsal framing" value={100} takes="4 / 4 usable takes" delay={48} color={c.amber} bold />
				</div>
				<div style={{fontSize: 26, color: c.subtle, marginTop: 'auto', opacity: interpolate(frame, [70, 90], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'})}}>
					Measured on synthetic movement takes from the Solake replay harness: arm sweep, side step, jump and a hand leaving the frame.
				</div>
			</AbsoluteFill>
		</Stage>
	);
};
