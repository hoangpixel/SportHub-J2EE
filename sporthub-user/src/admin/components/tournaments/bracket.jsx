import { CompetitionBracket } from '@/components/tournaments/CompetitionBracket';
import { VerifiedManagementBracket } from './verified-management-bracket';

export function Bracket(props) {
  return props.tournamentId != null
    ? <VerifiedManagementBracket {...props} />
    : <CompetitionBracket {...props} />;
}
