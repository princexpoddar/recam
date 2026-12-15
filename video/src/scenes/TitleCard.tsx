import type React from 'react';
import {AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig} from 'remotion';
import {Pill, Reveal, Stage} from '../components/Common';
import {LogoMark} from '../components/Logo';
import {c} from '../theme';

export const TitleCard: React.FC = () => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const pop = spring({frame, fps, config: {damping: 14, stiffness: 120}});
	return (
		<Stage glowX={50} glowY={45}>
			<AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', flexDirection: 'column', gap: 40}}>
				<div style={{scale: `${interpolate(pop, [0, 1], [0.4, 1])}`, opacity: pop, rotate: `${interpolate(pop, [0, 1], [-12, 0])}deg`}}>
					<LogoMark size={190} />
				</div>
				<Reveal delay={8}>
					<div style={{fontSize: 190, fontWeight: 800, letterSpacing: '-0.05em', lineHeight: 1}}>Solake</div>
				</Reveal>
				<Reveal delay={18}>
					<div style={{fontSize: 52, color: c.muted, fontWeight: 500}}>An AI camera crew for people who film themselves.</div>
				</Reveal>
				<Reveal delay={30} style={{display: 'flex', gap: 18, marginTop: 10}}>
					<Pill>100% on-device</Pill>
					<Pill>Works offline</Pill>
					<Pill>English + हिन्दी</Pill>
				</Reveal>
			</AbsoluteFill>
		</Stage>
	);
};
