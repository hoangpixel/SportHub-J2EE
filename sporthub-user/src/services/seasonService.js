// Explicit unavailable Java capabilities, never a runtime approval flag or synthetic response.
export const seasonRuntimeAvailable=false;
export const unavailableSeason=()=>Object.assign(new Error('Chức năng mùa chưa khả dụng trên J2EE. Catalog/detail/readiness và runtime chưa được phê duyệt.'),{response:{status:503},code:'JAVA_SEASON_UNAVAILABLE'});
const blocked=()=>Promise.reject(unavailableSeason());
export const seasonService=Object.freeze(Object.fromEntries(['list','detail','preview','completionPreview','complete','finalize','create','transition','void','readiness','scheduler','seasons','current','leaderboard','mine','matches'].map(name=>[name,blocked])));
