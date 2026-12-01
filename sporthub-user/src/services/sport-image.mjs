const legacySportImages = new Map([
  ['/images/sports/football.png', '/images/logo_sport/football.jpg'],
  ['/images/sports/badminton.png', '/images/logo_sport/badminton.jpg'],
  ['/images/sports/tennis.png', '/images/logo_sport/tennis.jpg'],
  ['/images/sports/basketball.png', '/images/logo_sport/basketball.jpg'],
  ['/images/sports/pickleball.png', '/images/logo_sport/pickleball.jpg'],
  ['/images/sports/volleyball.png', '/images/logo_sport/volleyball.jpg'],
]);

export function resolveSportImage(iconUrl) {
  if (typeof iconUrl !== 'string' || !iconUrl.trim()) return null;
  const source = iconUrl.trim();
  return legacySportImages.has(source) ? legacySportImages.get(source) : source;
}
