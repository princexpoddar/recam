import type React from 'react';
import {AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig} from 'remotion';
import {Pill, Reveal, Stage} from '../components/Common';
import {LogoMark} from '../components/Logo';
import {c, mono} from '../theme';

export const Outro: React.FC = () => {
	const frame = useCurrentFrame();
	const {fps} = useVideoConfig();
	const pop = spring({frame, fps, config: {damping: 16}});
	return (
		<Stage glowX={50} glowY={50}>
			<AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', flexDirection: 'column', gap: 34}}>
				<div style={{display: 'flex', alignItems: 'center', gap: 40, scale: `${interpolate(pop, [0, 1], [0.85, 1])}`, opacity: pop}}>
					<LogoMark size={150} />
					<div style={{fontSize: 170, fontWeight: 800, letterSpacing: '-0.05em'}}>Solake</div>
				</div>
				<Reveal delay={10}>
					<div style={{fontSize: 64, fontWeight: 600, letterSpacing: '-0.02em'}}>Your camera crew, in your phone.</div>
				</Reveal>
				<Reveal delay={22} style={{display: 'flex', gap: 18, marginTop: 16}}>
					<Pill style={{fontFamily: mono, fontSize: 32}}>princexpoddar.github.io/solake</Pill>
				</Reveal>
				<Reveal delay={34}>
					<div style={{fontSize: 28, color: c.subtle, marginTop: 30}}>iQOO Builders Cup · India Edition · Productivity track</div>
				</Reveal>
			</AbsoluteFill>
		</Stage>
	);
};
