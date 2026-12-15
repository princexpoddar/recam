import type React from 'react';
import {AbsoluteFill, interpolate, useCurrentFrame} from 'remotion';
import {Card, Eyebrow, Reveal, Stage} from '../components/Common';
import {c, mono} from '../theme';

const Chip: React.FC<{readonly title: string; readonly sub: string; readonly accent?: boolean}> = ({title, sub, accent}) => (
	<div
		style={{
			padding: '22px 26px',
			borderRadius: 18,
			background: accent ? 'rgba(251,146,60,0.12)' : '#1C1C1F',
			border: `1.5px solid ${accent ? 'rgba(251,146,60,0.45)' : c.border}`,
			minWidth: 250,
		}}
	>
		<div style={{fontSize: 32, fontWeight: 700, color: accent ? c.amber : c.fg}}>{title}</div>
		<div style={{fontSize: 23, color: c.muted, marginTop: 4}}>{sub}</div>
	</div>
);

/** A lane of stages with a pulse travelling along it. */
const Lane: React.FC<{
	readonly label: string;
	readonly rate: string;
	readonly delay: number;
	readonly speed: number;
	readonly chips: [string, string][];
}> = ({label, rate, delay, speed, chips}) => {
	const frame = useCurrentFrame();
	const pulse = ((frame - delay) * speed) % 100;
	return (
		<Reveal delay={delay}>
			<Card style={{padding: '30px 36px', position: 'relative', overflow: 'hidden'}}>
				<div style={{display: 'flex', justifyContent: 'space-between', marginBottom: 22}}>
					<div style={{fontSize: 30, fontWeight: 700}}>{label}</div>
					<div style={{fontSize: 24, fontFamily: mono, color: c.amber}}>{rate}</div>
				</div>
				<div style={{display: 'flex', alignItems: 'center', gap: 18, position: 'relative'}}>
					{chips.map(([t, s], i) => (
						<div key={t} style={{display: 'flex', alignItems: 'center', gap: 18}}>
							<Chip title={t} sub={s} accent={i === chips.length - 1} />
							{i < chips.length - 1 ? <div style={{fontSize: 34, color: c.subtle}}>→</div> : null}
						</div>
					))}
					<div
						style={{
							position: 'absolute',
							left: `${pulse}%`,
							top: -14,
							width: 120,
							height: 4,
							borderRadius: 2,
							background: `linear-gradient(90deg, transparent, ${c.amber}, transparent)`,
							opacity: frame > delay ? 1 : 0,
						}}
					/>
				</div>
			</Card>
		</Reveal>
	);
};

const Stat: React.FC<{readonly value: string; readonly label: string; readonly delay: number}> = ({value, label, delay}) => (
	<Reveal delay={delay} style={{flex: 1}}>
		<div style={{fontSize: 64, fontWeight: 800, letterSpacing: '-0.03em', color: c.fg}}>{value}</div>
		<div style={{fontSize: 26, color: c.muted}}>{label}</div>
	</Reveal>
);

export const UnderTheHood: React.FC = () => {
	const frame = useCurrentFrame();
	return (
		<Stage glowX={20} glowY={20}>
			<AbsoluteFill style={{padding: '100px 150px', flexDirection: 'column', gap: 30}}>
				<Reveal>
					<Eyebrow>Under the hood</Eyebrow>
				</Reveal>
				<Reveal delay={5}>
					<div style={{fontSize: 84, fontWeight: 800, letterSpacing: '-0.04em', lineHeight: 1.05}}>Fast rules. Slow reasoning. All on the phone.</div>
				</Reveal>
				<Lane
					label="Fast loop · deterministic, no model in the decision path"
					rate="15–30 Hz"
					delay={18}
					speed={2.2}
					chips={[
						['CameraX', 'frames + sensors'],
						['MediaPipe', 'pose, hands, face'],
						['Kotlin engine', 'rules + planner'],
						['Act', 'zoom, voice, haptics'],
					]}
				/>
				<Lane
					label="Slow loop · wakes only for free-form requests"
					rate="on demand"
					delay={34}
					speed={0.8}
					chips={[
						['Voice', 'English + हिन्दी'],
						['Grammar', 'instant commands'],
						['LiteRT-LM', 'on-device LLM'],
						['Tool calls', 'schema-checked'],
					]}
				/>
				<div style={{display: 'flex', gap: 40, marginTop: 14, opacity: interpolate(frame, [50, 60], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'})}}>
					<Stat value="0 bytes" label="leave the phone (no internet permission)" delay={52} />
					<Stat value="6" label="shot profiles with their own rules" delay={58} />
					<Stat value="219" label="automated tests, 19 replay scenarios" delay={64} />
				</div>
			</AbsoluteFill>
		</Stage>
	);
};
