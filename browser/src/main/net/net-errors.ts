/**
 * Names for the Chromium net errors a router load can end with. `did-fail-load` hands over an empty
 * description for some of them, which left bug reports with a bare "net error -354".
 */
const NAMES: Record<number, string> = {
  [-2]: 'ERR_FAILED',
  [-7]: 'ERR_TIMED_OUT',
  [-20]: 'ERR_BLOCKED_BY_CLIENT',
  [-21]: 'ERR_NETWORK_CHANGED',
  [-100]: 'ERR_CONNECTION_CLOSED',
  [-101]: 'ERR_CONNECTION_RESET',
  [-102]: 'ERR_CONNECTION_REFUSED',
  [-103]: 'ERR_CONNECTION_ABORTED',
  [-104]: 'ERR_CONNECTION_FAILED',
  [-105]: 'ERR_NAME_NOT_RESOLVED',
  [-106]: 'ERR_INTERNET_DISCONNECTED',
  [-107]: 'ERR_SSL_PROTOCOL_ERROR',
  [-109]: 'ERR_ADDRESS_UNREACHABLE',
  [-113]: 'ERR_SSL_VERSION_OR_CIPHER_MISMATCH',
  [-118]: 'ERR_CONNECTION_TIMED_OUT',
  [-130]: 'ERR_PROXY_CONNECTION_FAILED',
  [-200]: 'ERR_CERT_COMMON_NAME_INVALID',
  [-201]: 'ERR_CERT_DATE_INVALID',
  [-202]: 'ERR_CERT_AUTHORITY_INVALID',
  [-310]: 'ERR_TOO_MANY_REDIRECTS',
  [-312]: 'ERR_UNSAFE_PORT',
  [-320]: 'ERR_INVALID_RESPONSE',
  [-321]: 'ERR_INVALID_CHUNKED_ENCODING',
  [-324]: 'ERR_EMPTY_RESPONSE',
  [-325]: 'ERR_RESPONSE_HEADERS_TOO_BIG',
  [-346]: 'ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH',
  [-349]: 'ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION',
  [-350]: 'ERR_RESPONSE_HEADERS_MULTIPLE_LOCATION',
  [-354]: 'ERR_CONTENT_LENGTH_MISMATCH',
  [-355]: 'ERR_INCOMPLETE_CHUNKED_ENCODING',
  [-357]: 'ERR_RESPONSE_HEADERS_TRUNCATED',
  [-370]: 'ERR_INVALID_HTTP_RESPONSE',
  [-379]: 'ERR_HTTP_RESPONSE_CODE_FAILURE',
};

/** "ERR_CONTENT_LENGTH_MISMATCH (-354)"; "net error -999" for a number with no known name. */
export function netErrorText(code: number, description?: string): string {
  const name = description || NAMES[code];
  return name ? `${name} (${code})` : `net error ${code}`;
}
