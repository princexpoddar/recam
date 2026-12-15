import {Audio} from '@remotion/media';
import {linearTiming, TransitionSeries} from '@remotion/transitions';
import {fade} from '@remotion/transitions/fade';
import {slide} from '@remotion/transitions/slide';
import {interpolate, Sequence, staticFile} from 'remotion';
import {AppFlow, appFlowFrames, toOut} from './scenes/AppFlow';
import {Gestures} from './scenes/Gestures';
import {Hook} from './scenes/Hook';
import {Outro} from './scenes/Outro';
import {RehearsalIdea} from './scenes/RehearsalIdea';
import {Results} from './scenes/Results';
import {TitleCard} from './scenes/TitleCard';
import {UnderTheHood} from './scenes/UnderTheHood';

export const T = 15; // transition length
export const scenes = {hook: 230, title: 120, flow: appFlowFrames, idea: 270, results: 180, hood: 225, gestures: 150, outro: 190};
export const demoFrames = Object.values(scenes).reduce((a, b) => a + b, 0) - 7 * T;

/** Start frame of each scene in the finished video. */
const starts = (() => {
	const keys = Object.keys(scenes) as (keyof typeof scenes)[];
	const out = {} as Record<keyof typeof scenes, number>;
	let at = 0;
	for (const k of keys) {
		out[k] = at;
		at += scenes[k] - T;
	}
	return out;
})();

const Sfx: React.FC<{readonly src: string; readonly at: number; readonly volume?: number; readonly name: string}> = ({src, at, volume = 0.5, name}) => (
	<Sequence name={name} from={Math.max(0, Math.round(at))} durationInFrames={90} layout="none">
		<Audio src={staticFile(src)} volume={volume} />
	</Sequence>
);

export const Demo: React.FC = () => {
	const fadeT = linearTiming({durationInFrames: T});
	return (
		<>
			<TransitionSeries>
				<TransitionSeries.Sequence name="Hook" durationInFrames={scenes.hook}>
					<Hook />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={fade()} timing={fadeT} />
				<TransitionSeries.Sequence name="Title" durationInFrames={scenes.title}>
					<TitleCard />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={slide({direction: 'from-right'})} timing={fadeT} />
				<TransitionSeries.Sequence name="App flow" durationInFrames={scenes.flow}>
					<AppFlow />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={fade()} timing={fadeT} />
				<TransitionSeries.Sequence name="Rehearsal idea" durationInFrames={scenes.idea}>
					<RehearsalIdea />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={slide({direction: 'from-bottom'})} timing={fadeT} />
				<TransitionSeries.Sequence name="Results" durationInFrames={scenes.results}>
					<Results />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={fade()} timing={fadeT} />
				<TransitionSeries.Sequence name="Under the hood" durationInFrames={scenes.hood}>
					<UnderTheHood />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={slide({direction: 'from-right'})} timing={fadeT} />
				<TransitionSeries.Sequence name="Gestures" durationInFrames={scenes.gestures}>
					<Gestures />
				</TransitionSeries.Sequence>
				<TransitionSeries.Transition presentation={fade()} timing={fadeT} />
				<TransitionSeries.Sequence name="Outro" durationInFrames={scenes.outro}>
					<Outro />
				</TransitionSeries.Sequence>
			</TransitionSeries>

			<Audio
				name="Music"
				src={staticFile('music.wav')}
				volume={(f) => interpolate(f, [0, 10, demoFrames - 45, demoFrames], [0, 0.85, 0.85, 0], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'})}
			/>
			<Sfx name="Hand out" src="switch.wav" at={starts.hook + 96} volume={0.35} />
			<Sfx name="Whoosh to app" src="whoosh.wav" at={starts.flow - 4} volume={0.45} />
			<Sfx name="Verified" src="ding.wav" at={starts.flow + toOut(945)} volume={0.22} />
			<Sfx name="Whoosh to idea" src="whoosh.wav" at={starts.idea - 4} volume={0.35} />
			<Sfx name="Whoosh to results" src="whoosh.wav" at={starts.results - 4} volume={0.35} />
			<Sfx name="Whoosh to gestures" src="whoosh.wav" at={starts.gestures - 4} volume={0.3} />
		</>
	);
};
