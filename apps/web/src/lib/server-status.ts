import type { ServerStatus } from '@scanova/contracts/admin';

/**
 * What an administrator has to do something about, in full sentences, worst first. A second
 * copy that was never set up is a choice, so only the page "Server" mentions it. Neither is
 * "unknown" in here: then the page says what is missing.
 */
export function serverProblems(status: ServerStatus): string[] {
  const problems: string[] = [];
  if (status.disk?.low === true) {
    problems.push('The server’s disk is almost full.');
  }
  if (status.backup.state === 'NEVER') {
    problems.push('No backup has been made yet.');
  } else if (status.backup.state === 'LATE') {
    problems.push('Last night’s backup did not work.');
  }
  if (status.secondCopy.state === 'NEVER') {
    problems.push('The second copy is set up, but has not worked yet.');
  } else if (status.secondCopy.state === 'LATE') {
    problems.push('The second copy has not worked for three days.');
  }
  return problems;
}
