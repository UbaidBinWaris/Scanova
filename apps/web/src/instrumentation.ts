/** Next.js calls this once, when the server starts. */
export async function register(): Promise<void> {
  // Not configuration: Next.js puts the constant in at build time, so that Node.js modules stay out of other builds.
  // eslint-disable-next-line no-restricted-syntax
  if (process.env.NEXT_RUNTIME === 'nodejs') {
    const { allowLongUploads } = await import('./server/upload-time');
    allowLongUploads();
  }
}
