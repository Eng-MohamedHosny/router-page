/** The form-login registry: add a model here to support another router. */
import { hg531 } from './hg531';
import type { SignInModel } from './types';

export const SIGN_IN_MODELS: readonly SignInModel[] = [hg531];
export type { SignInModel, ScriptVerdict } from './types';
