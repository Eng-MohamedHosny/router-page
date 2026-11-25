/** Node's protocol names as the UI shows them. */
export function tlsLabel(protocol: string | undefined): string | null {
  switch (protocol) {
    case 'TLSv1':
      return 'TLS 1.0';
    case 'TLSv1.1':
      return 'TLS 1.1';
    case 'TLSv1.2':
      return 'TLS 1.2';
    case 'TLSv1.3':
      return 'TLS 1.3';
    default:
      return null;
  }
}
