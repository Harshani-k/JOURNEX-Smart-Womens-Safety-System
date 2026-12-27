"""
Generates clean, high-fidelity SVG visual mockups for the 9 key redesigned screens of JOURNEX.
Saved directly into docs/screenshots/
"""
import os

SCREENSHOTS_DIR = r"c:\Users\ELCOT\.gemini\antigravity-ide\scratch\JOURNEX\docs\screenshots"
os.makedirs(SCREENSHOTS_DIR, exist_ok=True)

# Color Palette Constants
BG_LIGHT = "#F8F7FC"
SURFACE = "#FFFFFF"
PRIMARY_PURPLE = "#673AB7"
PRIMARY_DARK = "#512DA8"
PRIMARY_LIGHT = "#D1C4E9"
PURPLE_CONTAINER = "#EDE7F6"
ON_PURPLE_CONTAINER = "#311B92"

TEXT_PRIMARY = "#1C1B1F"
TEXT_SECONDARY = "#49454F"
TEXT_MUTED = "#79747E"
DIVIDER = "#E7E0EC"
BORDER = "#E2DCED"

SAFE_GREEN = "#00897B"
SAFE_BG = "#E0F2F1"
WARN_AMBER = "#F57C00"
WARN_BG = "#FFF3E0"
DANGER_RED = "#D32F2F"
DANGER_BG = "#FFEBEE"

GUARDIAN_TEAL = "#00796B"
GUARDIAN_BG = "#E0F2F1"

def base_svg_frame(title, content):
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 400 820" width="400" height="820" style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;">
  <defs>
    <filter id="cardShadow" x="-5%" y="-5%" width="110%" height="115%" filterUnits="userSpaceOnUse">
      <feDropShadow dx="0" dy="2" stdDeviation="3" flood-color="#000000" flood-opacity="0.06"/>
    </filter>
    <filter id="sosShadow" x="-10%" y="-10%" width="120%" height="125%" filterUnits="userSpaceOnUse">
      <feDropShadow dx="0" dy="4" stdDeviation="6" flood-color="#D32F2F" flood-opacity="0.35"/>
    </filter>
  </defs>

  <!-- Device Outer Chassis -->
  <rect x="5" y="5" width="390" height="810" rx="36" fill="#1A1C1E" />
  <rect x="8" y="8" width="384" height="804" rx="33" fill="{BG_LIGHT}" />

  <!-- Status Bar -->
  <rect x="8" y="8" width="384" height="34" rx="33" fill="{SURFACE}" opacity="0.9" />
  <text x="32" y="30" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">09:41</text>
  <circle cx="340" cy="25" r="3.5" fill="{TEXT_PRIMARY}" />
  <path d="M 352 22 L 362 22 L 357 28 Z" fill="{TEXT_PRIMARY}" />
  <rect x="368" y="20" width="16" height="10" rx="2" fill="none" stroke="{TEXT_PRIMARY}" stroke-width="1.5" />
  <rect x="370" y="22" width="10" height="6" rx="1" fill="{TEXT_PRIMARY}" />

  <!-- App Header / TopBar -->
  <rect x="8" y="42" width="384" height="52" fill="{SURFACE}" />
  <line x1="8" y1="94" x2="392" y2="94" stroke="{DIVIDER}" stroke-width="1" />
  <circle cx="36" cy="68" r="14" fill="{PURPLE_CONTAINER}" />
  <text x="36" y="73" fill="{PRIMARY_PURPLE}" font-size="15" font-weight="bold" text-anchor="middle">JX</text>
  <text x="60" y="73" fill="{PRIMARY_PURPLE}" font-size="17" font-weight="700" letter-spacing="0.5">{title}</text>

  <!-- Inner Scrollable Canvas -->
  {content}

  <!-- Home Indicator -->
  <rect x="140" y="800" width="120" height="4" rx="2" fill="#79747E" opacity="0.5"/>
</svg>"""

# 1. User Dashboard
user_dashboard_content = f"""
  <!-- SOS Quick Panic Strip -->
  <g transform="translate(24, 106)" filter="url(#sosShadow)">
    <rect x="0" y="0" width="352" height="48" rx="14" fill="{DANGER_RED}" />
    <circle cx="28" cy="24" r="14" fill="#FFFFFF" fill-opacity="0.25"/>
    <text x="28" y="29" fill="#FFFFFF" font-size="14" font-weight="bold" text-anchor="middle">!</text>
    <text x="52" y="29" fill="#FFFFFF" font-size="14" font-weight="700" letter-spacing="0.5">INSTANT SOS PANIC</text>
    <rect x="256" y="10" width="84" height="28" rx="8" fill="#FFFFFF" />
    <text x="298" y="28" fill="{DANGER_RED}" font-size="11" font-weight="700" text-anchor="middle">HOLD 3s</text>
  </g>

  <!-- Journey Status Card (Ready / Idle) -->
  <g transform="translate(24, 166)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="96" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="32" r="16" fill="{SAFE_BG}" />
    <text x="28" y="37" fill="{SAFE_GREEN}" font-size="14" text-anchor="middle">✓</text>
    <text x="54" y="28" fill="{TEXT_PRIMARY}" font-size="15" font-weight="600">Ready to Travel</text>
    <text x="54" y="44" fill="{TEXT_SECONDARY}" font-size="12">Autonomous protection on standby</text>
    
    <rect x="250" y="18" width="90" height="22" rx="6" fill="{SAFE_BG}" />
    <text x="295" y="33" fill="{SAFE_GREEN}" font-size="10" font-weight="600" text-anchor="middle">STANDBY</text>
    
    <!-- Action inside card -->
    <rect x="16" y="58" width="320" height="28" rx="8" fill="{PRIMARY_PURPLE}"/>
    <text x="176" y="76" fill="#FFFFFF" font-size="12" font-weight="600" text-anchor="middle">+ Start Safe Journey</text>
  </g>

  <!-- Section: Core Safety Utilities -->
  <text x="26" y="282" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Core Safety Tools</text>

  <!-- FIXED HORIZONTAL COMPACT TRUSTED CONTACTS CARD -->
  <g transform="translate(24, 294)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="62" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="31" r="15" fill="{PURPLE_CONTAINER}" />
    <text x="28" y="36" fill="{PRIMARY_PURPLE}" font-size="13" text-anchor="middle">👥</text>
    <text x="52" y="27" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Trusted Emergency Contacts</text>
    <text x="52" y="44" fill="{TEXT_SECONDARY}" font-size="11">3 guardians verified &amp; connected</text>
    
    <!-- Non-wrapping horizontal badge -->
    <rect x="242" y="20" width="82" height="22" rx="6" fill="{SAFE_BG}" />
    <text x="283" y="35" fill="{SAFE_GREEN}" font-size="10" font-weight="600" text-anchor="middle">3 Connected</text>
    <text x="334" y="35" fill="{TEXT_MUTED}" font-size="14">›</text>
  </g>

  <!-- Fake Call / Safe Exit Card -->
  <g transform="translate(24, 366)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="58" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="29" r="15" fill="{PURPLE_CONTAINER}" />
    <text x="28" y="34" fill="{PRIMARY_PURPLE}" font-size="13" text-anchor="middle">📞</text>
    <text x="52" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Safe Exit &amp; Fake Call</text>
    <text x="52" y="42" fill="{TEXT_SECONDARY}" font-size="11">Realistic incoming ringtone trigger</text>
    <text x="334" y="34" fill="{TEXT_MUTED}" font-size="14">›</text>
  </g>

  <!-- Safe Places Card -->
  <g transform="translate(24, 434)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="58" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="29" r="15" fill="{PURPLE_CONTAINER}" />
    <text x="28" y="34" fill="{PRIMARY_PURPLE}" font-size="13" text-anchor="middle">🛡️</text>
    <text x="52" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Safe Places Directory</text>
    <text x="52" y="42" fill="{TEXT_SECONDARY}" font-size="11">Verified 24/7 police, clinics, metro</text>
    <rect x="258" y="18" width="66" height="22" rx="6" fill="{PURPLE_CONTAINER}" />
    <text x="291" y="33" fill="{ON_PURPLE_CONTAINER}" font-size="10" font-weight="600" text-anchor="middle">Nearby</text>
    <text x="334" y="34" fill="{TEXT_MUTED}" font-size="14">›</text>
  </g>

  <!-- Incident Journal Card -->
  <g transform="translate(24, 502)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="58" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="29" r="15" fill="{PURPLE_CONTAINER}" />
    <text x="28" y="34" fill="{PRIMARY_PURPLE}" font-size="13" text-anchor="middle">🔒</text>
    <text x="52" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Safety Incident Journal</text>
    <text x="52" y="42" fill="{TEXT_SECONDARY}" font-size="11">Hardware AES-256 encrypted logs</text>
    <text x="334" y="34" fill="{TEXT_MUTED}" font-size="14">›</text>
  </g>

  <!-- Recent Travel History -->
  <text x="26" y="582" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Recent Travel</text>
  <g transform="translate(24, 594)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="66" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="26" fill="{TEXT_PRIMARY}" font-size="13" font-weight="600">Downtown Tech Hub → Home Safe Base</text>
    <text x="16" y="44" fill="{TEXT_MUTED}" font-size="11">Yesterday 20:15 • 3 check-ins satisfied • Risk: Low (0.04)</text>
    <rect x="260" y="16" width="76" height="20" rx="6" fill="{SAFE_BG}"/>
    <text x="298" y="30" fill="{SAFE_GREEN}" font-size="10" font-weight="600" text-anchor="middle">COMPLETED</text>
  </g>

  <!-- Compact Bottom Navigation -->
  <rect x="8" y="736" width="384" height="60" fill="{SURFACE}" />
  <line x1="8" y1="736" x2="392" y2="736" stroke="{DIVIDER}" stroke-width="1" />
  
  <text x="56" y="762" fill="{PRIMARY_PURPLE}" font-size="18" text-anchor="middle">🏠</text>
  <text x="56" y="778" fill="{PRIMARY_PURPLE}" font-size="10" font-weight="700" text-anchor="middle">Home</text>
  
  <text x="150" y="762" fill="{TEXT_MUTED}" font-size="18" text-anchor="middle">📍</text>
  <text x="150" y="778" fill="{TEXT_MUTED}" font-size="10" text-anchor="middle">Journey</text>
  
  <text x="244" y="762" fill="{TEXT_MUTED}" font-size="18" text-anchor="middle">🕒</text>
  <text x="244" y="778" fill="{TEXT_MUTED}" font-size="10" text-anchor="middle">History</text>
  
  <text x="338" y="762" fill="{TEXT_MUTED}" font-size="18" text-anchor="middle">⚙️</text>
  <text x="338" y="778" fill="{TEXT_MUTED}" font-size="10" text-anchor="middle">Settings</text>
"""

# 2. Parent Dashboard
parent_dashboard_content = f"""
  <!-- Family Member Selector Header -->
  <g transform="translate(24, 106)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="66" rx="14" fill="{SURFACE}" stroke="{GUARDIAN_TEAL}" stroke-width="1.5"/>
    <circle cx="32" cy="33" r="18" fill="{GUARDIAN_BG}" />
    <text x="32" y="39" fill="{GUARDIAN_TEAL}" font-size="15" font-weight="bold" text-anchor="middle">E</text>
    <text x="60" y="28" fill="{TEXT_PRIMARY}" font-size="15" font-weight="700">Elena Smith</text>
    <text x="60" y="46" fill="{TEXT_SECONDARY}" font-size="11">Linked Member • Consent Active</text>
    
    <rect x="244" y="20" width="94" height="24" rx="8" fill="{SAFE_BG}" />
    <text x="291" y="36" fill="{SAFE_GREEN}" font-size="11" font-weight="700" text-anchor="middle">● IN TRANSIT</text>
  </g>

  <!-- Live Journey Status Section -->
  <g transform="translate(24, 184)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="154" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <text x="16" y="24" fill="{TEXT_PRIMARY}" font-size="13" font-weight="700">Active Journey Telemetry</text>
    <line x1="16" y1="34" x2="336" y2="34" stroke="{DIVIDER}" stroke-width="1"/>
    
    <!-- Row 1: Start & ETA -->
    <text x="16" y="54" fill="{TEXT_MUTED}" font-size="11">Started At</text>
    <text x="16" y="70" fill="{TEXT_PRIMARY}" font-size="13" font-weight="600">09:15 AM</text>
    
    <text x="140" y="54" fill="{TEXT_MUTED}" font-size="11">Expected Arrival</text>
    <text x="140" y="70" fill="{PRIMARY_PURPLE}" font-size="13" font-weight="700">09:55 AM (On Time)</text>

    <text x="260" y="54" fill="{TEXT_MUTED}" font-size="11">Check-In</text>
    <rect x="258" y="58" width="78" height="18" rx="4" fill="{SAFE_BG}"/>
    <text x="297" y="71" fill="{SAFE_GREEN}" font-size="10" font-weight="600" text-anchor="middle">Satisfied</text>

    <!-- Row 2: Location & Update -->
    <text x="16" y="100" fill="{TEXT_MUTED}" font-size="11">Latest Shared Coordinates</text>
    <text x="16" y="116" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">12.9716° N, 77.5946° E (MG Road)</text>
    <text x="16" y="132" fill="{TEXT_SECONDARY}" font-size="10">Last GPS ping: 42s ago • Accuracy: ±4.2m</text>

    <rect x="250" y="104" width="86" height="30" rx="8" fill="{GUARDIAN_BG}"/>
    <text x="293" y="123" fill="{GUARDIAN_TEAL}" font-size="11" font-weight="700" text-anchor="middle">View Map</text>
  </g>

  <!-- Safety Telemetry Grid -->
  <text x="26" y="360" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Safety Verification Metrics</text>

  <g transform="translate(24, 372)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="168" height="74" rx="12" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="14" y="24" fill="{TEXT_MUTED}" font-size="11">Route Deviation</text>
    <text x="14" y="44" fill="{SAFE_GREEN}" font-size="15" font-weight="700">Nominal</text>
    <text x="14" y="60" fill="{TEXT_SECONDARY}" font-size="10">On expected path</text>
  </g>

  <g transform="translate(208, 372)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="168" height="74" rx="12" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="14" y="24" fill="{TEXT_MUTED}" font-size="11">Unexpected Stops</text>
    <text x="14" y="44" fill="{SAFE_GREEN}" font-size="15" font-weight="700">None</text>
    <text x="14" y="60" fill="{TEXT_SECONDARY}" font-size="10">Smooth vehicle transit</text>
  </g>

  <!-- SOS Alert Status Card (Safe) -->
  <g transform="translate(24, 458)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="64" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="32" r="14" fill="{SAFE_BG}" />
    <text x="28" y="37" fill="{SAFE_GREEN}" font-size="13" text-anchor="middle">🛡️</text>
    <text x="52" y="26" fill="{TEXT_PRIMARY}" font-size="13" font-weight="700">SOS Emergency Status</text>
    <text x="52" y="44" fill="{TEXT_SECONDARY}" font-size="11">All safety monitors calm • No alarms dispatched</text>
    <rect x="256" y="20" width="80" height="22" rx="6" fill="{SAFE_BG}" />
    <text x="296" y="35" fill="{SAFE_GREEN}" font-size="10" font-weight="700" text-anchor="middle">SECURE</text>
  </g>

  <!-- Authorized Journey History -->
  <text x="26" y="546" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Authorized Shared History</text>
  <g transform="translate(24, 558)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="60" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="24" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">Univ Campus → Student Hostel</text>
    <text x="16" y="42" fill="{TEXT_MUTED}" font-size="10">27 Nov 2026, 18:30 • Reached Safely • 0 Alerts</text>
    <text x="330" y="34" fill="{TEXT_MUTED}" font-size="14">›</text>
  </g>

  <!-- Consent and Refresh Strip -->
  <g transform="translate(24, 630)">
    <rect x="0" y="0" width="352" height="42" rx="10" fill="{GUARDIAN_BG}"/>
    <text x="176" y="26" fill="{GUARDIAN_TEAL}" font-size="12" font-weight="600" text-anchor="middle">🔒 Authorized via Cryptographic Guardian Token</text>
  </g>

  <!-- Bottom Guardian Nav -->
  <rect x="8" y="736" width="384" height="60" fill="{SURFACE}" />
  <line x1="8" y1="736" x2="392" y2="736" stroke="{DIVIDER}" stroke-width="1" />
  <text x="100" y="762" fill="{GUARDIAN_TEAL}" font-size="18" text-anchor="middle">🛡️</text>
  <text x="100" y="778" fill="{GUARDIAN_TEAL}" font-size="10" font-weight="700" text-anchor="middle">Guardian Portal</text>
  <text x="300" y="762" fill="{TEXT_MUTED}" font-size="18" text-anchor="middle">🔄</text>
  <text x="300" y="778" fill="{TEXT_MUTED}" font-size="10" text-anchor="middle">Link Member</text>
"""

# 3. Login Selection Screen
login_selection_content = f"""
  <g transform="translate(24, 110)">
    <text x="176" y="20" fill="{PRIMARY_PURPLE}" font-size="22" font-weight="800" text-anchor="middle">Welcome to JOURNEX</text>
    <text x="176" y="42" fill="{TEXT_SECONDARY}" font-size="12" text-anchor="middle">Your safety. Your journey. Your peace of mind.</text>
  </g>

  <!-- Option 1: User Login Card -->
  <g transform="translate(24, 180)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="180" rx="16" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <circle cx="44" cy="46" r="22" fill="{PURPLE_CONTAINER}" />
    <text x="44" y="53" fill="{PRIMARY_PURPLE}" font-size="20" text-anchor="middle">👩</text>
    
    <text x="78" y="40" fill="{TEXT_PRIMARY}" font-size="17" font-weight="700">User Login</text>
    <text x="78" y="58" fill="{TEXT_SECONDARY}" font-size="12">Personal Travel Protection</text>
    
    <text x="24" y="96" fill="{TEXT_SECONDARY}" font-size="12">Monitor your journey, activate adaptive check-ins, Safe Places havens, and emergency SOS triggers.</text>
    
    <rect x="24" y="120" width="304" height="42" rx="10" fill="{PRIMARY_PURPLE}" />
    <text x="176" y="146" fill="#FFFFFF" font-size="13" font-weight="600" text-anchor="middle">Continue as User →</text>
  </g>

  <!-- Option 2: Parent / Guardian Login Card -->
  <g transform="translate(24, 380)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="180" rx="16" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <circle cx="44" cy="46" r="22" fill="{GUARDIAN_BG}" />
    <text x="44" y="53" fill="{GUARDIAN_TEAL}" font-size="20" text-anchor="middle">👨‍👩‍👧</text>
    
    <text x="78" y="40" fill="{TEXT_PRIMARY}" font-size="17" font-weight="700">Parent / Guardian Login</text>
    <text x="78" y="58" fill="{GUARDIAN_TEAL}" font-size="12" font-weight="600">Family Peace of Mind</text>
    
    <text x="24" y="96" fill="{TEXT_SECONDARY}" font-size="12">Stay informed about your authorized loved one's live journey status, arrival alerts, and safety status.</text>
    
    <rect x="24" y="120" width="304" height="42" rx="10" fill="{GUARDIAN_TEAL}" />
    <text x="176" y="146" fill="#FFFFFF" font-size="13" font-weight="600" text-anchor="middle">Continue as Parent / Guardian →</text>
  </g>

  <!-- Bottom Registration Link -->
  <g transform="translate(24, 600)">
    <text x="176" y="20" fill="{TEXT_SECONDARY}" font-size="13" text-anchor="middle">New to JOURNEX?</text>
    <text x="176" y="42" fill="{PRIMARY_PURPLE}" font-size="14" font-weight="700" text-anchor="middle">Create an Account</text>
  </g>

  <g transform="translate(24, 680)">
    <text x="176" y="20" fill="{TEXT_MUTED}" font-size="11" text-anchor="middle">End-to-End Cryptographic Security • ISO 27001 Compliant</text>
  </g>
"""

# 4. Journey Setup Screen
journey_setup_content = f"""
  <g transform="translate(24, 110)">
    <text x="0" y="20" fill="{TEXT_PRIMARY}" font-size="18" font-weight="700">Plan Safe Journey</text>
    <text x="0" y="38" fill="{TEXT_SECONDARY}" font-size="12">Autonomous anomaly detection will be enabled</text>
  </g>

  <!-- Destination Form Card -->
  <g transform="translate(24, 160)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="230" rx="16" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <text x="20" y="30" fill="{TEXT_MUTED}" font-size="11" font-weight="600">ORIGIN</text>
    <rect x="20" y="38" width="312" height="40" rx="8" fill="{BG_LIGHT}" stroke="{DIVIDER}" stroke-width="1"/>
    <text x="32" y="63" fill="{TEXT_PRIMARY}" font-size="12">📍 Current GPS (Koramangala 4th Block)</text>

    <text x="20" y="104" fill="{TEXT_MUTED}" font-size="11" font-weight="600">DESTINATION</text>
    <rect x="20" y="112" width="312" height="40" rx="8" fill="{SURFACE}" stroke="{PRIMARY_PURPLE}" stroke-width="1.5"/>
    <text x="32" y="137" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">Indiranagar Metro Station</text>

    <!-- Travel Mode Selector Chips -->
    <text x="20" y="174" fill="{TEXT_MUTED}" font-size="11" font-weight="600">TRAVEL MODE</text>
    
    <rect x="20" y="184" width="70" height="30" rx="15" fill="{PURPLE_CONTAINER}" stroke="{PRIMARY_PURPLE}" stroke-width="1"/>
    <text x="55" y="203" fill="{ON_PURPLE_CONTAINER}" font-size="11" font-weight="600" text-anchor="middle">🚕 Cab</text>

    <rect x="98" y="184" width="70" height="30" rx="15" fill="{SURFACE}" stroke="{DIVIDER}" stroke-width="1"/>
    <text x="133" y="203" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">🚌 Bus</text>

    <rect x="176" y="184" width="70" height="30" rx="15" fill="{SURFACE}" stroke="{DIVIDER}" stroke-width="1"/>
    <text x="211" y="203" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">🚶 Walk</text>

    <rect x="254" y="184" width="76" height="30" rx="15" fill="{SURFACE}" stroke="{DIVIDER}" stroke-width="1"/>
    <text x="292" y="203" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">🚇 Metro</text>
  </g>

  <!-- ETA and Safety Interval Settings -->
  <g transform="translate(24, 410)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="150" rx="16" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <text x="20" y="30" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Adaptive Safety Check-In Frequency</text>
    <text x="20" y="48" fill="{TEXT_SECONDARY}" font-size="11">App will prompt for 1-tap affirmation along your route</text>
    
    <!-- Frequency Selector -->
    <rect x="20" y="66" width="96" height="32" rx="8" fill="{PURPLE_CONTAINER}"/>
    <text x="68" y="86" fill="{PRIMARY_PURPLE}" font-size="11" font-weight="700" text-anchor="middle">Every 15 min</text>

    <rect x="124" y="66" width="96" height="32" rx="8" fill="{BG_LIGHT}"/>
    <text x="172" y="86" fill="{TEXT_MUTED}" font-size="11" text-anchor="middle">Every 30 min</text>

    <rect x="228" y="66" width="96" height="32" rx="8" fill="{BG_LIGHT}"/>
    <text x="276" y="86" fill="{TEXT_MUTED}" font-size="11" text-anchor="middle">Dynamic ML</text>

    <text x="20" y="124" fill="{TEXT_MUTED}" font-size="11">Estimated duration: 32 mins • Expected arrival: 10:15 AM</text>
  </g>

  <!-- Start Journey CTA -->
  <g transform="translate(24, 580)">
    <rect x="0" y="0" width="352" height="48" rx="14" fill="{PRIMARY_PURPLE}"/>
    <text x="176" y="29" fill="#FFFFFF" font-size="15" font-weight="700" text-anchor="middle">Start Active Journey</text>
  </g>
"""

# 5. Active Journey Tracking
active_tracking_content = f"""
  <!-- High Level Alert Bar -->
  <g transform="translate(24, 106)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="48" rx="12" fill="{SAFE_BG}" stroke="{SAFE_GREEN}" stroke-width="1"/>
    <circle cx="24" cy="24" r="8" fill="{SAFE_GREEN}"/>
    <text x="42" y="29" fill="{SAFE_GREEN}" font-size="12" font-weight="700">LIVE TRACKING ACTIVE • NO ANOMALIES DETECTED</text>
  </g>

  <!-- Dynamic Map View Mock -->
  <g transform="translate(24, 164)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="170" rx="16" fill="#E8ECEF" stroke="{BORDER}" stroke-width="1"/>
    
    <!-- Roads -->
    <path d="M 20 80 Q 120 40 220 90 T 330 60" fill="none" stroke="#FFFFFF" stroke-width="12" />
    <path d="M 160 10 L 170 160" fill="none" stroke="#FFFFFF" stroke-width="8" />

    <!-- Current Position Marker -->
    <circle cx="180" cy="80" r="14" fill="{PRIMARY_LIGHT}" opacity="0.6"/>
    <circle cx="180" cy="80" r="8" fill="{PRIMARY_PURPLE}"/>
    <circle cx="180" cy="80" r="3" fill="#FFFFFF"/>

    <!-- Destination Pin -->
    <circle cx="310" cy="60" r="10" fill="{DANGER_RED}"/>
    <text x="310" y="64" fill="#FFFFFF" font-size="9" font-weight="bold" text-anchor="middle">🏁</text>

    <!-- Overlay Badge -->
    <rect x="12" y="12" width="130" height="24" rx="6" fill="{SURFACE}" opacity="0.95"/>
    <text x="77" y="28" fill="{TEXT_PRIMARY}" font-size="10" font-weight="600" text-anchor="middle">📍 4.8 km to Indiranagar</text>
  </g>

  <!-- ML Risk & Telemetry Card -->
  <g transform="translate(24, 346)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="110" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    
    <text x="16" y="24" fill="{TEXT_PRIMARY}" font-size="13" font-weight="700">Random Forest Anomaly Assessment</text>
    
    <!-- Progress Bar for Risk Score -->
    <rect x="16" y="36" width="320" height="8" rx="4" fill="{BG_LIGHT}" />
    <rect x="16" y="36" width="35" height="8" rx="4" fill="{SAFE_GREEN}" />
    
    <text x="16" y="60" fill="{TEXT_SECONDARY}" font-size="11">Current Risk Score: <tspan fill="{SAFE_GREEN}" font-weight="700">0.08 (Minimal)</tspan></text>
    <text x="16" y="76" fill="{TEXT_MUTED}" font-size="10">Telemetry: Speed 28 km/h • GPS Confidence: 99.2% • Route: On-track</text>
    <text x="16" y="92" fill="{TEXT_MUTED}" font-size="10">Offline Sync: 0 pending records • Battery: 84%</text>
  </g>

  <!-- Adaptive Check-in Banner -->
  <g transform="translate(24, 468)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="92" rx="14" fill="{PURPLE_CONTAINER}" stroke="{PRIMARY_LIGHT}" stroke-width="1"/>
    
    <text x="16" y="26" fill="{ON_PURPLE_CONTAINER}" font-size="13" font-weight="700">Adaptive Check-In Countdown</text>
    <text x="16" y="44" fill="{TEXT_SECONDARY}" font-size="11">Please confirm your safety before the timer expires</text>
    
    <text x="16" y="74" fill="{PRIMARY_PURPLE}" font-size="20" font-weight="800">04:12</text>
    
    <rect x="200" y="52" width="136" height="30" rx="8" fill="{PRIMARY_PURPLE}"/>
    <text x="268" y="71" fill="#FFFFFF" font-size="11" font-weight="700" text-anchor="middle">✓ I am Safe</text>
  </g>

  <!-- Emergency & End Journey Actions -->
  <g transform="translate(24, 572)">
    <rect x="0" y="0" width="168" height="44" rx="12" fill="{DANGER_RED}"/>
    <text x="84" y="27" fill="#FFFFFF" font-size="13" font-weight="700" text-anchor="middle">EMERGENCY SOS</text>
    
    <rect x="184" y="0" width="168" height="44" rx="12" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1.5"/>
    <text x="268" y="27" fill="{TEXT_PRIMARY}" font-size="13" font-weight="600" text-anchor="middle">End Journey</text>
  </g>
"""

# 6. SOS Emergency Screen
sos_emergency_content = f"""
  <!-- Panic Alert Hero Banner -->
  <g transform="translate(24, 110)" filter="url(#sosShadow)">
    <rect x="0" y="0" width="352" height="150" rx="18" fill="{DANGER_RED}"/>
    <circle cx="176" cy="48" r="28" fill="#FFFFFF" fill-opacity="0.2"/>
    <text x="176" y="57" fill="#FFFFFF" font-size="28" font-weight="bold" text-anchor="middle">🚨</text>
    <text x="176" y="98" fill="#FFFFFF" font-size="20" font-weight="800" text-anchor="middle">EMERGENCY SOS ACTIVE</text>
    <text x="176" y="118" fill="#FFFFFF" font-size="12" text-anchor="middle">Alerting guardians and local response teams</text>
  </g>

  <!-- Countdown / Escalation Step -->
  <g transform="translate(24, 276)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="190" rx="16" fill="{SURFACE}" stroke="{DANGER_RED}" stroke-width="1.5"/>
    
    <text x="176" y="32" fill="{TEXT_PRIMARY}" font-size="15" font-weight="700" text-anchor="middle">Dispatching in</text>
    <text x="176" y="75" fill="{DANGER_RED}" font-size="38" font-weight="900" text-anchor="middle">03s</text>
    
    <line x1="20" y1="92" x2="332" y2="92" stroke="{DIVIDER}" stroke-width="1"/>
    
    <!-- Dispatch steps -->
    <circle cx="36" cy="116" r="8" fill="{DANGER_RED}"/>
    <text x="36" y="119" fill="#FFFFFF" font-size="9" text-anchor="middle">✓</text>
    <text x="56" y="120" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">SMS with GPS Location coordinates</text>
    
    <circle cx="36" cy="144" r="8" fill="{DANGER_RED}"/>
    <text x="36" y="147" fill="#FFFFFF" font-size="9" text-anchor="middle">✓</text>
    <text x="56" y="148" fill="{TEXT_PRIMARY}" font-size="12" font-weight="600">Automated Guardian Siren Phone Call</text>

    <circle cx="36" cy="170" r="8" fill="{TEXT_MUTED}"/>
    <text x="56" y="174" fill="{TEXT_MUTED}" font-size="12">Nearest Police Precinct Dispatch</text>
  </g>

  <!-- Cancel False Alarm Button -->
  <g transform="translate(24, 482)">
    <rect x="0" y="0" width="352" height="48" rx="14" fill="{SURFACE}" stroke="{TEXT_SECONDARY}" stroke-width="1.5"/>
    <text x="176" y="29" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700" text-anchor="middle">Cancel SOS (False Alarm)</text>
  </g>

  <!-- Instant Dial Direct Police Button -->
  <g transform="translate(24, 542)">
    <rect x="0" y="0" width="352" height="48" rx="14" fill="{DANGER_RED}"/>
    <text x="176" y="29" fill="#FFFFFF" font-size="14" font-weight="700" text-anchor="middle">Direct Dial 112 / Police Immediately</text>
  </g>
"""

# 7. Trusted Contacts Screen
trusted_contacts_content = f"""
  <g transform="translate(24, 110)">
    <text x="0" y="20" fill="{TEXT_PRIMARY}" font-size="18" font-weight="700">Trusted Contacts</text>
    <text x="0" y="38" fill="{TEXT_SECONDARY}" font-size="12">Guardians who receive live alerts &amp; SOS broadcasts</text>
  </g>

  <!-- Contact 1 -->
  <g transform="translate(24, 160)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="66" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="32" cy="33" r="18" fill="{PURPLE_CONTAINER}"/>
    <text x="32" y="39" fill="{PRIMARY_PURPLE}" font-size="15" font-weight="bold" text-anchor="middle">M</text>
    <text x="60" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Mom (Mary Smith)</text>
    <text x="60" y="44" fill="{TEXT_SECONDARY}" font-size="11">+1 (555) 019-2831 • Primary Guardian</text>
    
    <rect x="250" y="20" width="84" height="24" rx="6" fill="{SAFE_BG}"/>
    <text x="292" y="36" fill="{SAFE_GREEN}" font-size="10" font-weight="700" text-anchor="middle">VERIFIED</text>
  </g>

  <!-- Contact 2 -->
  <g transform="translate(24, 238)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="66" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="32" cy="33" r="18" fill="{GUARDIAN_BG}"/>
    <text x="32" y="39" fill="{GUARDIAN_TEAL}" font-size="15" font-weight="bold" text-anchor="middle">D</text>
    <text x="60" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">David Smith (Dad)</text>
    <text x="60" y="44" fill="{TEXT_SECONDARY}" font-size="11">+1 (555) 019-2832 • Secondary Guardian</text>
    
    <rect x="250" y="20" width="84" height="24" rx="6" fill="{SAFE_BG}"/>
    <text x="292" y="36" fill="{SAFE_GREEN}" font-size="10" font-weight="700" text-anchor="middle">VERIFIED</text>
  </g>

  <!-- Contact 3 -->
  <g transform="translate(24, 316)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="66" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="32" cy="33" r="18" fill="{BG_LIGHT}"/>
    <text x="32" y="39" fill="{TEXT_SECONDARY}" font-size="15" font-weight="bold" text-anchor="middle">S</text>
    <text x="60" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Sarah Jenkins</text>
    <text x="60" y="44" fill="{TEXT_SECONDARY}" font-size="11">+1 (555) 438-9921 • Roommate</text>
    
    <rect x="250" y="20" width="84" height="24" rx="6" fill="{PURPLE_CONTAINER}"/>
    <text x="292" y="36" fill="{ON_PURPLE_CONTAINER}" font-size="10" font-weight="700" text-anchor="middle">CONNECTED</text>
  </g>

  <!-- Add New Contact Button -->
  <g transform="translate(24, 400)">
    <rect x="0" y="0" width="352" height="46" rx="14" fill="{PRIMARY_PURPLE}"/>
    <text x="176" y="28" fill="#FFFFFF" font-size="13" font-weight="600" text-anchor="middle">+ Add Trusted Guardian</text>
  </g>

  <!-- Guardian Pairing Code Callout -->
  <g transform="translate(24, 464)">
    <rect x="0" y="0" width="352" height="80" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="26" fill="{TEXT_PRIMARY}" font-size="12" font-weight="700">Parent Portal Invitation Code</text>
    <text x="16" y="44" fill="{TEXT_SECONDARY}" font-size="11">Share this one-time code to authorize parent linking</text>
    <text x="16" y="66" fill="{PRIMARY_PURPLE}" font-size="15" font-weight="800" letter-spacing="2">JX-8942-LK</text>
  </g>
"""

# 8. Safe Places Screen
safe_places_content = f"""
  <g transform="translate(24, 110)">
    <text x="0" y="20" fill="{TEXT_PRIMARY}" font-size="18" font-weight="700">Safe Places Directory</text>
    <text x="0" y="38" fill="{TEXT_SECONDARY}" font-size="12">Verified 24/7 security havens, police stations &amp; hospitals</text>
  </g>

  <!-- Filter chips -->
  <g transform="translate(24, 156)">
    <rect x="0" y="0" width="56" height="28" rx="14" fill="{PRIMARY_PURPLE}"/>
    <text x="28" y="18" fill="#FFFFFF" font-size="11" font-weight="600" text-anchor="middle">All</text>

    <rect x="64" y="0" width="80" height="28" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="104" y="18" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">👮 Police</text>

    <rect x="152" y="0" width="88" height="28" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="196" y="18" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">🏥 Medical</text>

    <rect x="248" y="0" width="82" height="28" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="289" y="18" fill="{TEXT_SECONDARY}" font-size="11" text-anchor="middle">🚇 Transit</text>
  </g>

  <!-- Place 1 -->
  <g transform="translate(24, 202)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="82" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="32" r="16" fill="{PURPLE_CONTAINER}"/>
    <text x="28" y="37" fill="{PRIMARY_PURPLE}" font-size="14" text-anchor="middle">👮</text>
    <text x="54" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Central Police Station</text>
    <text x="54" y="44" fill="{TEXT_SECONDARY}" font-size="11">Open 24/7 • Dedicated Women's Safety Desk</text>
    <text x="54" y="62" fill="{SAFE_GREEN}" font-size="11" font-weight="600">0.4 km away • 5 min walk</text>

    <rect x="264" y="24" width="72" height="28" rx="8" fill="{PRIMARY_PURPLE}"/>
    <text x="300" y="42" fill="#FFFFFF" font-size="10" font-weight="700" text-anchor="middle">Directions</text>
  </g>

  <!-- Place 2 -->
  <g transform="translate(24, 296)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="82" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="32" r="16" fill="{SAFE_BG}"/>
    <text x="28" y="37" fill="{SAFE_GREEN}" font-size="14" text-anchor="middle">🏥</text>
    <text x="54" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">St. Mary's General Hospital</text>
    <text x="54" y="44" fill="{TEXT_SECONDARY}" font-size="11">24/7 Emergency Room &amp; Security Guards</text>
    <text x="54" y="62" fill="{SAFE_GREEN}" font-size="11" font-weight="600">0.9 km away • 3 min drive</text>

    <rect x="264" y="24" width="72" height="28" rx="8" fill="{PRIMARY_PURPLE}"/>
    <text x="300" y="42" fill="#FFFFFF" font-size="10" font-weight="700" text-anchor="middle">Directions</text>
  </g>

  <!-- Place 3 -->
  <g transform="translate(24, 390)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="82" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <circle cx="28" cy="32" r="16" fill="{PURPLE_CONTAINER}"/>
    <text x="28" y="37" fill="{PRIMARY_PURPLE}" font-size="14" text-anchor="middle">🚇</text>
    <text x="54" y="26" fill="{TEXT_PRIMARY}" font-size="14" font-weight="700">Indiranagar Metro Station</text>
    <text x="54" y="44" fill="{TEXT_SECONDARY}" font-size="11">Security booth &amp; illuminated haven</text>
    <text x="54" y="62" fill="{SAFE_GREEN}" font-size="11" font-weight="600">1.2 km away • 12 min walk</text>

    <rect x="264" y="24" width="72" height="28" rx="8" fill="{PRIMARY_PURPLE}"/>
    <text x="300" y="42" fill="#FFFFFF" font-size="10" font-weight="700" text-anchor="middle">Directions</text>
  </g>
"""

# 9. Privacy Settings Screen
privacy_settings_content = f"""
  <g transform="translate(24, 110)">
    <text x="0" y="20" fill="{TEXT_PRIMARY}" font-size="18" font-weight="700">Privacy &amp; Data Controls</text>
    <text x="0" y="38" fill="{TEXT_SECONDARY}" font-size="12">You control when and who sees your travel information</text>
  </g>

  <!-- Setting 1: Live Location Broadcasting -->
  <g transform="translate(24, 160)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="74" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="28" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Live Journey Location Broadcast</text>
    <text x="16" y="46" fill="{TEXT_SECONDARY}" font-size="11">Only broadcast coordinates while journey is active</text>
    
    <!-- Switch ON -->
    <rect x="290" y="22" width="46" height="26" rx="13" fill="{PRIMARY_PURPLE}"/>
    <circle cx="323" cy="35" r="10" fill="#FFFFFF"/>
  </g>

  <!-- Setting 2: Parent Sharing Permission -->
  <g transform="translate(24, 246)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="74" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="28" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Parent / Guardian Real-Time Sync</text>
    <text x="16" y="46" fill="{TEXT_SECONDARY}" font-size="11">Permit linked parents to view telemetry</text>
    
    <!-- Switch ON -->
    <rect x="290" y="22" width="46" height="26" rx="13" fill="{PRIMARY_PURPLE}"/>
    <circle cx="323" cy="35" r="10" fill="#FFFFFF"/>
  </g>

  <!-- Setting 3: Incognito Mode -->
  <g transform="translate(24, 332)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="74" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="28" fill="{TEXT_PRIMARY}" font-size="14" font-weight="600">Incognito / Private Mode</text>
    <text x="16" y="46" fill="{TEXT_SECONDARY}" font-size="11">Temporarily pause all telemetry synchronization</text>
    
    <!-- Switch OFF -->
    <rect x="290" y="22" width="46" height="26" rx="13" fill="{DIVIDER}"/>
    <circle cx="303" cy="35" r="10" fill="#FFFFFF"/>
  </g>

  <!-- Setting 4: Data Retention & Zero-Knowledge Encryption -->
  <g transform="translate(24, 420)" filter="url(#cardShadow)">
    <rect x="0" y="0" width="352" height="110" rx="14" fill="{SURFACE}" stroke="{BORDER}" stroke-width="1"/>
    <text x="16" y="26" fill="{TEXT_PRIMARY}" font-size="13" font-weight="700">Zero-Knowledge Hardware Vault</text>
    <text x="16" y="44" fill="{TEXT_SECONDARY}" font-size="11">Safety incidents and journal entries are encrypted using Android Keystore AES-256-GCM. JOURNEX cloud servers cannot decrypt your private journal logs.</text>
    <text x="16" y="92" fill="{SAFE_GREEN}" font-size="11" font-weight="600">🔒 Vault Status: Enforced &amp; Sealed</text>
  </g>
"""

screens = [
    ("user_dashboard.svg", "JOURNEX", user_dashboard_content),
    ("parent_dashboard.svg", "Guardian Portal", parent_dashboard_content),
    ("login_selection.svg", "Account Selection", login_selection_content),
    ("journey_setup.svg", "New Journey", journey_setup_content),
    ("active_tracking.svg", "Live Tracking", active_tracking_content),
    ("sos_emergency.svg", "Emergency SOS", sos_emergency_content),
    ("trusted_contacts.svg", "Guardians", trusted_contacts_content),
    ("safe_places.svg", "Safe Places", safe_places_content),
    ("privacy_settings.svg", "Privacy Controls", privacy_settings_content),
]

for filename, title, content in screens:
    svg_code = base_svg_frame(title, content)
    filepath = os.path.join(SCREENSHOTS_DIR, filename)
    with open(filepath, "w", encoding="utf-8") as f:
        f.write(svg_code)
    print(f"Generated {filepath}")

print("All 9 screenshots generated successfully.")
