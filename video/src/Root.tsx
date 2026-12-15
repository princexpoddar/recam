import {Composition, Folder} from 'remotion';
import {Demo, demoFrames} from './Demo';
import {AppFlow, appFlowFrames} from './scenes/AppFlow';
import {Hook} from './scenes/Hook';
import {RehearsalIdea} from './scenes/RehearsalIdea';
import {TitleCard} from './scenes/TitleCard';

export const RemotionRoot: React.FC = () => (
	<>
		<Composition id="SolakeDemo" component={Demo} durationInFrames={demoFrames} fps={30} width={1920} height={1080} />
		<Folder name="Scenes">
			<Composition id="Hook" component={Hook} durationInFrames={230} fps={30} width={1920} height={1080} />
			<Composition id="Title" component={TitleCard} durationInFrames={120} fps={30} width={1920} height={1080} />
			<Composition id="AppFlow" component={AppFlow} durationInFrames={appFlowFrames} fps={30} width={1920} height={1080} />
			<Composition id="RehearsalIdea" component={RehearsalIdea} durationInFrames={270} fps={30} width={1920} height={1080} />
		</Folder>
	</>
);
