import type { SvgIconComponent } from '@mui/icons-material'
import AddCard from '@mui/icons-material/AddCard'
import AddRounded from '@mui/icons-material/AddRounded'
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded'
import ArrowUpwardRounded from '@mui/icons-material/ArrowUpwardRounded'
import CheckRounded from '@mui/icons-material/CheckRounded'
import CreditCard from '@mui/icons-material/CreditCard'
import Payments from '@mui/icons-material/Payments'
import { Box, ButtonBase, GlobalStyles, Typography } from '@mui/material'
import { keyframes } from '@mui/material/styles'
import { Link as RouterLink } from 'react-router-dom'
import { colors, radius } from '../../theme/tokens'

/* ---------- Motion ---------- */

/** Bill: the card swipes left and settles, like a card going through a reader. */
const billIcon = keyframes`
  0%, 62%, 100% { transform: translateX(0) rotate(0deg); }
  70% { transform: translateX(-5px) rotate(-10deg); }
  80% { transform: translateX(4px) rotate(4deg); }
  88% { transform: translateX(0) rotate(0deg); }
`
/** Add funds: the card dips down (money going in). */
const addIcon = keyframes`
  0%, 62%, 100% { transform: translateY(0) scale(1); }
  72% { transform: translateY(4px) scale(.94); }
  84% { transform: translateY(-3px) scale(1.04); }
  92% { transform: translateY(0) scale(1); }
`
/** Withdraw: the notes lift up (money going out). */
const withdrawIcon = keyframes`
  0%, 62%, 100% { transform: translateY(0); }
  74% { transform: translateY(-6px); }
  86% { transform: translateY(1px); }
  94% { transform: translateY(0); }
`
/** Badge: ✓ pops, + pulses, ↑ nudges upward. */
const badgePop = keyframes`
  0%, 66%, 100% { transform: scale(1); }
  76% { transform: scale(1.3); }
  86% { transform: scale(.92); }
`
const badgeRise = keyframes`
  0%, 66%, 100% { transform: translateY(0); opacity: 1; }
  78% { transform: translateY(-7px); opacity: 0; }
  79% { transform: translateY(7px); opacity: 0; }
  90% { transform: translateY(0); opacity: 1; }
`
/** Soft shine that sweeps across the icon tile. */
const shine = keyframes`
  0%, 60% { transform: translateX(-120%) skewX(-20deg); }
  80%, 100% { transform: translateX(220%) skewX(-20deg); }
`
/** The spark makes one lap of the card edge (3 seconds)… */
const sparkSpin = keyframes`
  from { --qa-spark-angle: 0deg; }
  to { --qa-spark-angle: 360deg; }
`
/** …fading in at the start and out at the end. */
const sparkFade = keyframes`
  0% { opacity: 0; }
  5% { opacity: 1; }
  90% { opacity: 1; }
  100% { opacity: 0; }
`

interface QuickAction {
  title: string
  text: string
  to: string
  /** The filled version of the icon this screen uses in the sidebar. */
  icon: SvgIconComponent
  badge: SvgIconComponent
  iconMotion: string
  badgeMotion: string
  /** Card wash, border, icon tile gradient and arrow colour. */
  bg: string
  border: string
  tile: [string, string]
  accent: string
}

/** Same three screens as the sidebar's Bill payments, Add funds and Withdraw funds links. */
const ACTIONS: readonly QuickAction[] = [
  {
    title: 'Bill Payments',
    text: 'Pay utility and other bills quickly and securely.',
    to: '/bills',
    icon: CreditCard,
    badge: CheckRounded,
    iconMotion: billIcon,
    badgeMotion: badgePop,
    bg: 'linear-gradient(135deg, #F3F8FF 0%, #E2EEFF 100%)',
    border: '#CFE0FA',
    tile: ['#5B9BFF', '#2563EB'],
    accent: '#2563EB',
  },
  {
    title: 'Add Funds',
    text: 'Load money into your wallet instantly.',
    to: '/add-funds',
    icon: AddCard,
    badge: AddRounded,
    iconMotion: addIcon,
    badgeMotion: badgePop,
    bg: 'linear-gradient(135deg, #F6F3FF 0%, #E8E0FF 100%)',
    border: '#DCD0FB',
    tile: ['#8B6CFF', '#5B3FD6'],
    accent: '#5B3FD6',
  },
  {
    title: 'Withdraw Funds',
    text: 'Transfer funds to your bank account.',
    to: '/withdraw',
    icon: Payments,
    badge: ArrowUpwardRounded,
    iconMotion: withdrawIcon,
    badgeMotion: badgeRise,
    bg: 'linear-gradient(135deg, #EFFBF9 0%, #D6F4EF 100%)',
    border: '#BFEAE3',
    tile: ['#2CC3B5', '#0E8F8A'],
    accent: '#0E9A94',
  },
]

/** Each icon animation repeats every 5 seconds: about 3 seconds still, then about 2 seconds of motion. */
const LOOP = '5s'

/**
 * Three large shortcut cards on the dashboard of every role that can move money (everyone except the Platform Admin).
 * `animated` adds the icon motion and a single lap of white light around each card when the dashboard opens.
 * All motion is switched off for people who ask their system for reduced motion.
 */
export function QuickActionCards({ animated = false }: { animated?: boolean }) {
  return (
    <>
      {animated && (
        // Lets the browser animate the spark's angle smoothly. Browsers without @property simply skip the lap.
        <GlobalStyles styles={{ '@property --qa-spark-angle': { syntax: "'<angle>'", inherits: 'false', initialValue: '0deg' } }} />
      )}
      <Box component="nav" aria-label="Quick actions" sx={{ display: 'grid', gap: 2, gridTemplateColumns: 'repeat(auto-fit, minmax(260px, 1fr))' }}>
        {ACTIONS.map((a, i) => {
          const Icon = a.icon
          const Badge = a.badge
          // Icons take turns (a small wave across the row); the spark runs on all three cards at the same moment.
          const delay = `${i * 0.35}s`
          return (
            <ButtonBase
              key={a.to}
              component={RouterLink}
              to={a.to}
              focusRipple
              sx={{
                position: 'relative',
                display: 'flex', alignItems: 'center', gap: 2, minWidth: 0, justifyContent: 'flex-start', textAlign: 'left',
                p: { xs: 2, md: 2.5 }, minHeight: 116, borderRadius: `${radius.card}px`,
                background: a.bg, border: `1px solid ${a.border}`,
                transition: 'transform .15s ease, box-shadow .15s ease',
                '&:hover': { transform: 'translateY(-2px)', boxShadow: '0 10px 24px rgba(20,33,61,.10)' },
                '&:hover .qa-arrow': { transform: 'translateX(3px)' },
                '&:hover .qa-tile': { transform: 'scale(1.06)' },
                '&:focus-visible': { outline: `3px solid ${a.accent}`, outlineOffset: 2 },
                ...(animated && {
                  '@media (prefers-reduced-motion: reduce)': { '& .qa-spark': { display: 'none' }, '& *, & *::before, & *::after': { animation: 'none !important' } },
                }),
              }}
            >
              {animated && (
                // The spark: a conic gradient drawn only on a thin ring at the card edge and turned once.
                // The glow sits on this wrapper so it is not cut away by the ring's mask.
                <Box
                  className="qa-spark"
                  aria-hidden
                  sx={{
                    position: 'absolute', inset: -2, borderRadius: `${radius.card + 2}px`, pointerEvents: 'none', zIndex: 1,
                    filter: `drop-shadow(0 0 3px #fff) drop-shadow(0 0 6px ${a.accent}) drop-shadow(0 0 10px ${a.tile[0]}99)`,
                    '&::before': {
                      content: '""', position: 'absolute', inset: 0, borderRadius: 'inherit', padding: '3px',
                      background: `conic-gradient(from var(--qa-spark-angle), transparent 0deg, transparent 250deg, ${a.accent}55 290deg, ${a.accent} 325deg, ${a.tile[0]} 342deg, #fff 352deg, #fff 357deg, transparent 360deg)`,
                      WebkitMask: 'linear-gradient(#000 0 0) content-box, linear-gradient(#000 0 0)',
                      WebkitMaskComposite: 'xor',
                      mask: 'linear-gradient(#000 0 0) content-box exclude, linear-gradient(#000 0 0)',
                      opacity: 0,
                      animation: `${sparkSpin} 3s linear 0.3s 1, ${sparkFade} 3s ease-in-out 0.3s 1 both`,
                    },
                  }}
                />
              )}
              <Box aria-hidden sx={{ position: 'relative', flexShrink: 0, width: 78, height: 78 }}>
                <Box
                  className="qa-tile"
                  sx={{
                    position: 'relative', overflow: 'hidden',
                    width: 78, height: 78, borderRadius: '22px', display: 'grid', placeItems: 'center',
                    background: `linear-gradient(145deg, ${a.tile[0]} 0%, ${a.tile[1]} 100%)`,
                    boxShadow: `0 8px 18px ${a.tile[1]}55, inset 0 1px 0 rgba(255,255,255,.45)`,
                    transition: 'transform .2s ease',
                    ...(animated && {
                      '&::after': {
                        content: '""', position: 'absolute', top: 0, bottom: 0, left: 0, width: '45%',
                        background: 'linear-gradient(90deg, transparent, rgba(255,255,255,.45), transparent)',
                        animation: `${shine} ${LOOP} ease-in-out ${delay} infinite`,
                      },
                    }),
                  }}
                >
                  <Icon
                    sx={{
                      fontSize: 54, color: '#fff', filter: 'drop-shadow(0 2px 3px rgba(0,0,0,.22))',
                      ...(animated && { animation: `${a.iconMotion} ${LOOP} ease-in-out ${delay} infinite` }),
                    }}
                  />
                </Box>
                <Box
                  sx={{
                    position: 'absolute', right: -6, bottom: -6, width: 30, height: 30, borderRadius: '50%', overflow: 'hidden',
                    display: 'grid', placeItems: 'center', bgcolor: '#fff', color: a.accent,
                    border: `2px solid ${a.accent}`, boxShadow: '0 2px 6px rgba(20,33,61,.15)',
                  }}
                >
                  <Badge sx={{ fontSize: 19, ...(animated && { animation: `${a.badgeMotion} ${LOOP} ease-in-out ${delay} infinite` }) }} />
                </Box>
              </Box>
              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Typography sx={{ fontSize: { xs: 18, md: 20 }, fontWeight: 700, color: colors.text, lineHeight: 1.25 }}>{a.title}</Typography>
                <Typography sx={{ mt: 0.5, fontSize: 14, color: colors.textSecondary }}>{a.text}</Typography>
              </Box>
              <Box
                className="qa-arrow"
                aria-hidden
                sx={{ flexShrink: 0, width: 44, height: 44, borderRadius: '50%', display: 'grid', placeItems: 'center', bgcolor: a.accent, color: '#fff', boxShadow: `0 6px 14px ${a.accent}55`, transition: 'transform .15s ease' }}
              >
                <ArrowForwardRounded />
              </Box>
            </ButtonBase>
          )
        })}
      </Box>
    </>
  )
}
