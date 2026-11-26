/** The form-login registry: add a model here to support another router. */
import { hg531 } from './hg531';
import type { SignInModel } from './types';
import { zyxelSpa } from './zyxel-spa';

export const SIGN_IN_MODELS: readonly SignInModel[] = [hg531, zyxelSpa];
export type { SignInModel, ProbeVerdict, ScriptVerdict, VerifyState } from './types';
