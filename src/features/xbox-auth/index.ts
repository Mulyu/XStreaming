// Public API for the xbox-auth feature: app-level Xbox (xCloud)
// authentication startup. The interactive sign-in itself is now fully
// native (XboxSignInDialog.kt/XboxMsalSignInDialog.kt) -- see
// authSession.ts's own comment on ensureAuthentication() for how a
// silent refresh still picks the right method.
export {useXboxAuthBootstrap} from './model/useXboxAuthBootstrap';
export {ensureAuthentication} from './api/authSession';
export {
  loadStreamingTime,
  getContentAccessAuthorization,
} from './api/streamingTime';
export type {StreamingTimeResult} from './api/streamingTime';
