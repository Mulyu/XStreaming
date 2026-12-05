import store from '../../../shared/lib/reduxStore';
import {debugFactory} from '../../../shared/lib/debug';
import Authentication from '../../../Authentication';
import MsalAuthentication from '../../../MsalAuthentication';
import {
  isSignedIn as isGfnSignedIn,
  getValidTokens as getValidGfnTokens,
} from '../../../entities/gfn-account';
import {saveSignalingCloudRegions} from '../../../entities/xbox-token';

const log = debugFactory('xboxAuthSession');

const MSAL = 'msal';

// The xCloud (Xbox) authentication object lives in the Redux store -- Settings,
// the stream screens and the xCloud session client all read it from there --
// and is created once at app start (see useXboxAuthBootstrap), not by any
// screen. Completion updates Redux, which the screens pick up reactively.

const authenticationCompleted = (streamingTokens: any, webToken: any) => {
  log.info('Authentication completed');
  store.dispatch({type: 'SET_STREAMING_TOKEN', payload: streamingTokens});
  store.dispatch({type: 'SET_WEB_TOKEN', payload: webToken});
  store.dispatch({type: 'SET_LOGIN', payload: true});
  // Mirrored into MMKV for the native Settings screen's own "Signal server"
  // row (SignalingCloudRegions.kt) -- see signalingCloudRegions.ts's own
  // comment for why that needs a copy of its own. Only overwrites the cache
  // when this particular result actually has a region list: matches
  // useSettingsScreen.ts's own xgpuRegions ref, which likewise only
  // reassigns when streamingTokens.xCloudToken is present, keeping
  // whatever it last saw rather than going blank on a refresh that
  // happened not to carry one (e.g. an xHomeToken-only cache hit).
  const signalingCloudRegions = streamingTokens?.xCloudToken?.getRegions?.();
  if (signalingCloudRegions && signalingCloudRegions.length > 0) {
    saveSignalingCloudRegions(signalingCloudRegions);
  }
};

// Interactive sign-in is now fully native (XboxSignInDialog.kt/
// XboxMsalSignInDialog.kt report their own failures directly, with no JS
// involved), so a failure here is always one of the silent, best-effort
// checks below -- xCloud sign-in is optional, so it is logged, not shown.
const authenticationFailed = (message: string) => {
  log.info('Silent xCloud auth check failed (non-blocking):', message);
};

// Returns the app's authentication object, creating (and registering it in
// Redux) on first use. Idempotent and synchronous, so anything that needs the
// object can simply call it.
export const ensureAuthentication = (): any => {
  const existing = store.getState().authentication;
  if (existing) {
    return existing;
  }
  log.info('Authentication initial.');
  let authentication: any = new Authentication(
    authenticationCompleted,
    authenticationFailed,
  );
  authentication._tokenStore.load();
  if (authentication._tokenStore.getAuthenticationMethod() === MSAL) {
    log.info('Using MSAL authentication method.');
    authentication = new MsalAuthentication(
      authenticationCompleted,
      authenticationFailed,
    );
  }
  store.dispatch({type: 'SET_AUTHENTICATION', payload: authentication});
  return authentication;
};

// The silent, best-effort "keep the tokens fresh" check run once at launch
// (and again when the network comes back): never blocks the UI and never
// prompts. GFN is refreshed the same way if signed in; xCloud only if not
// already signed in this process.
export const runSilentAuthCheck = (): void => {
  if (isGfnSignedIn()) {
    getValidGfnTokens().catch(() => {});
  }
  if (store.getState().isLogined) {
    return;
  }
  ensureAuthentication()
    .checkAuthentication()
    .catch(() => {});
};
