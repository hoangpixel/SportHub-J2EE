import { ReadState } from '@/components/shared/season-ui';

export function AdminReadState({ error, ...props }) {
  const displayError = error?.response
    ? { ...error, response: { ...error.response, data: {} } }
    : error;
  return <ReadState {...props} error={displayError} />;
}
