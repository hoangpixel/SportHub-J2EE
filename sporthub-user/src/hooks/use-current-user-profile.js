import { useEffect, useState } from 'react';
import { userService } from '@/services/userService';
import { cacheCurrentUserProfile } from '@/services/currentUserProfile';

export default function useCurrentUserProfile(token) {
  const [profile, setProfile] = useState(null);
  useEffect(() => {
    if (!token) { setProfile(null); return; }
    let active = true, revision = 0;
    const update = event => {
      if (event.detail) { revision++; setProfile(event.detail); }
    };
    window.addEventListener('userProfileUpdated', update);
    const requestRevision = revision;
    userService.getProfile().then(data => {
      if (active && revision === requestRevision) { cacheCurrentUserProfile(data); setProfile(data); }
    }).catch(() => { /* Keep initials/current published profile if the request fails. */ });
    return () => { active = false; window.removeEventListener('userProfileUpdated', update); };
  }, [token]);
  return profile;
}
