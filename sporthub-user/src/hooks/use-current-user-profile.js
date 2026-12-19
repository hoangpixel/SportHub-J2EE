import { useEffect, useState } from 'react';
import { userService } from '@/services/userService';
import { cacheCurrentUserProfile } from '@/services/currentUserProfile';

export default function useCurrentUserProfile(token) {
  const [profile, setProfile] = useState(null);
  useEffect(() => {
    setProfile(null);
    if (!token) return;
    let active = true,
      revision = 0;
    const update = (event) => {
      if (event.detail && token === localStorage.getItem('accessToken')) {
        revision++;
        setProfile({ token, data: event.detail });
      }
    };
    window.addEventListener('userProfileUpdated', update);
    const requestRevision = revision;
    userService
      .getProfile()
      .then((data) => {
        if (
          active &&
          revision === requestRevision &&
          token === localStorage.getItem('accessToken')
        ) {
          cacheCurrentUserProfile(data);
          setProfile({ token, data });
        }
      })
      .catch(() => {

      });
    return () => {
      active = false;
      window.removeEventListener('userProfileUpdated', update);
    };
  }, [token]);
  return profile?.token === token ? profile.data : null;
}
