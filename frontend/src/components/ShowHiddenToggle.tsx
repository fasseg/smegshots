import { useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { localPin } from '../auth/localPin';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { EyeIcon, EyeOffIcon } from './HideIcon';
import { PinDialog } from './PinForm';

/** Global top bar toggle that mixes hidden items into every list; turning on asks for the local PIN if one is set. */
export function ShowHiddenToggle() {
  const { user } = useAuth();
  const { showHidden, setShowHidden } = useShowHidden();
  const [pinOpen, setPinOpen] = useState(false);

  const press = () => {
    if (showHidden) setShowHidden(false);
    else if (user != null && localPin.hasPin(user.id)) setPinOpen(true);
    else setShowHidden(true);
  };
  const verified = () => {
    setPinOpen(false);
    setShowHidden(true);
  };

  return (
    <>
      <button type="button" className="btn btn-small show-hidden-toggle" aria-pressed={showHidden} onClick={press}>
        {showHidden ? <EyeIcon /> : <EyeOffIcon />} Show hidden
      </button>
      {user != null && <PinDialog open={pinOpen} userId={user.id} onVerified={verified} onClose={() => setPinOpen(false)} />}
    </>
  );
}
