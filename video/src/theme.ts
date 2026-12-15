import {loadFont} from '@remotion/google-fonts/Geist';
import {loadFont as loadMono} from '@remotion/google-fonts/GeistMono';

export const {fontFamily: sans} = loadFont('normal', {weights: ['400', '500', '600', '700', '800'], subsets: ['latin']});
export const {fontFamily: mono} = loadMono('normal', {weights: ['500'], subsets: ['latin']});

/** SABER dark tokens, as in the app's ui/Theme.kt. */
export const c = {
	bg: '#09090B',
	card: '#141416',
	cardTop: '#1C1C1F',
	border: '#27272A',
	fg: '#FAFAFA',
	muted: '#A1A1AA',
	subtle: '#71717A',
	saffron: '#EA580C',
	amber: '#FB923C',
	success: '#22C55E',
	danger: '#EF4444',
};

export const ease = [0.16, 1, 0.3, 1] as const;
