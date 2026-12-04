export function cacheCurrentUserProfile(profile) {
  try {
    const stored = JSON.parse(localStorage.getItem('user') || '{}');
    localStorage.setItem('user', JSON.stringify({ ...stored, ...profile }));
  } catch {

  }
}

export function publishCurrentUserProfile(profile) {
  cacheCurrentUserProfile(profile);
  window.dispatchEvent(new CustomEvent('userProfileUpdated', { detail: profile }));
}
