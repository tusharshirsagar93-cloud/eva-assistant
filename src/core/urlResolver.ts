const KNOWN_SITES: Record<string, string> = {
  bookmyshow: 'https://in.bookmyshow.com',
  'book my show': 'https://in.bookmyshow.com',
  'बुकमायशो': 'https://in.bookmyshow.com',
  amazon: 'https://www.amazon.in',
  'अमेज़न': 'https://www.amazon.in',
  flipkart: 'https://www.flipkart.com',
  'फ्लिपकार्ट': 'https://www.flipkart.com',
  myntra: 'https://www.myntra.com',
  ajio: 'https://www.ajio.com',
  meesho: 'https://www.meesho.com',
  nykaa: 'https://www.nykaa.com',
  google: 'https://www.google.com',
  'गूगल': 'https://www.google.com',
  youtube: 'https://www.youtube.com',
  gmail: 'https://mail.google.com',
  maps: 'https://maps.google.com',
  'google maps': 'https://maps.google.com',
  whatsapp: 'https://web.whatsapp.com',
  'whatsapp web': 'https://web.whatsapp.com',
  instagram: 'https://www.instagram.com',
  facebook: 'https://www.facebook.com',
  twitter: 'https://x.com',
  linkedin: 'https://www.linkedin.com',
  reddit: 'https://www.reddit.com',
  github: 'https://github.com',
  stackoverflow: 'https://stackoverflow.com',
  wikipedia: 'https://www.wikipedia.org',
  netflix: 'https://www.netflix.com',
  hotstar: 'https://www.hotstar.com',
  'prime video': 'https://www.primevideo.com',
  jiocinema: 'https://www.jiocinema.com',
  spotify: 'https://open.spotify.com',
  paytm: 'https://paytm.com',
  phonepe: 'https://www.phonepe.com',
  zomato: 'https://www.zomato.com',
  swiggy: 'https://www.swiggy.com',
  irctc: 'https://www.irctc.co.in',
  makemytrip: 'https://www.makemytrip.com',
  oyo: 'https://www.oyorooms.com',
  chatgpt: 'https://chatgpt.com',
  gemini: 'https://gemini.google.com',
  speedtest: 'https://www.speedtest.net',
  weather: 'https://www.google.com/search?q=weather',
};

function normalizeWords(value: string): string {
  return value
    .toLowerCase()
    .replace(/[^\p{L}\p{N}.:/ -]/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export const EvaUrlResolver = {
  knownSites(): string[] {
    return Object.keys(KNOWN_SITES);
  },

  resolve(raw: string, allowBareDomainFallback = true): string | null {
    let candidate = raw
      .trim()
      .replace(/^["',.!?।]+|["',.!?।]+$/g, '')
      .replace(/\s+/g, ' ');
    if (!candidate) return null;

    const lower = normalizeWords(candidate);
    if (KNOWN_SITES[lower]) return KNOWN_SITES[lower];

    const compact = lower.replace(/\s+/g, '').replace(/^www\./, '');
    for (const [k, v] of Object.entries(KNOWN_SITES)) {
      if (k.replace(/\s+/g, '') === compact) return v;
    }

    candidate = candidate.replace(/^(open|kholo|khol do|открой)\s+/i, '').trim();
    if (/^https?:\/\//i.test(candidate)) return candidate;
    if (/^[a-z0-9.-]+\.[a-z]{2,}(\/.*)?$/i.test(candidate)) {
      return `https://${candidate}`;
    }
    if (!allowBareDomainFallback) return null;
    if (/^[a-z0-9-]{2,}$/i.test(candidate)) {
      return `https://www.${candidate}.com`;
    }
    return null;
  },

  searchUrlFor(siteUrl: string, query: string): string {
    const encoded = encodeURIComponent(query);
    const host = siteUrl.toLowerCase();
    if (host.includes('youtube.')) return `https://www.youtube.com/results?search_query=${encoded}`;
    if (host.includes('amazon.')) return `https://www.amazon.in/s?k=${encoded}`;
    if (host.includes('flipkart.')) return `https://www.flipkart.com/search?q=${encoded}`;
    if (host.includes('google.')) return `https://www.google.com/search?q=${encoded}`;
    if (host.includes('myntra.')) return `https://www.myntra.com/${encoded}`;
    if (host.includes('zomato.')) return `https://www.zomato.com/search?q=${encoded}`;
    if (host.includes('swiggy.')) return `https://www.swiggy.com/search?query=${encoded}`;
    const domain = siteUrl.split('://')[1]?.split('/')[0]?.replace(/^www\./, '') ?? '';
    return `https://www.google.com/search?q=${encoded}+site%3A${domain}`;
  },
};
