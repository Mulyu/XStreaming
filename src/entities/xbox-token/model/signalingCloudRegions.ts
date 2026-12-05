import {storage} from '../../../shared/lib/mmkv';
import type {StreamingRegion} from './streamingtoken';

const STORE_KEY = 'xbox.signalingCloudRegions';

// A small, separately-cached copy of the signed-in account's xCloud
// streaming token's own getRegions() -- the "Signal server" row's option
// list, which the JS Settings screen (since deleted; the Settings screen is
// now fully native) used to read straight off the live xCloudToken held in
// Redux. The native Settings screen has neither Redux nor a bridge, so
// authSession.ts's authenticationCompleted()
// mirrors this list into MMKV whenever it refreshes, for
// SignalingCloudRegions.kt's own read side to pick up -- the one bit of
// data that row needs this screen's own storage.ts settings blob doesn't
// already carry (signaling_cloud_name, the CHOSEN region, still lives
// there, same as before).
export const saveSignalingCloudRegions = (regions: StreamingRegion[]): void => {
  try {
    storage.set(
      STORE_KEY,
      JSON.stringify(
        regions.map(r => ({name: r.name, isDefault: !!r.isDefault})),
      ),
    );
  } catch {
    // Best effort -- the row just shows no options until the next refresh.
  }
};
