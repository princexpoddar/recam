import type React from 'react';
import {AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig} from 'remotion';
import {Card, Eyebrow, Reveal, Stage} from '../components/Common';
import {c} from '../theme';

const Gesture: React.FC<{readonly emoji: string; readonly name: string; readonly action: string; readonly delay: number}> = ({emoji, name, action, delay}) => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const p = spring({frame: frame - delay, fps, config: {damping: 12, stiffness: 140}});
	return (
		<Card style={{flex: 1, textAlign: 'center', padding: '48px 24px', scale: `${interpolate(p, [0, 1], [0.7, 1])}`, opacity: p}}>
			<div style={{fontSize: 120, lineHeight: 1}}>{emoji}</div>
			<div style={{fontSize: 40, fontWeight: 700, marginTop: 26}}>{name}</div>
			<div style={{fontSize: 30, color: c.amber, marginTop: 8}}>{action}</div>
		</Card>
	);
};

export const Gestures: React.FC = () => (
	<Stage glowX={50} glowY={90}>
		<AbsoluteFill style={{padding: '130px 150px', flexDirection: 'column', gap: 30}}>
			<Reveal>
				<Eyebrow>Hands-free</Eyebrow>
			</Reveal>
			<Reveal delay={5}>
				<div style={{fontSize: 92, fontWeight: 800, letterSpacing: '-0.04em'}}>Direct it from across the room.</div>
			</Reveal>
			<Reveal delay={12}>
				<div style={{fontSize: 38, color: c.muted}}>Hold a gesture, or say “start”, “stop”, “take five photos” — in English or Hindi.</div>
			</Reveal>
			<div style={{display: 'flex', gap: 28, marginTop: 40}}>
				<Gesture emoji="👍" name="Thumb up" action="Start" delay={22} />
				<Gesture emoji="✋" name="Open palm" action="Stop" delay={30} />
				<Gesture emoji="✌️" name="Victory" action="Photo" delay={38} />
				<Gesture emoji="✊" name="Closed fist" action="End session" delay={46} />
			</div>
		</AbsoluteFill>
	</Stage>
);
