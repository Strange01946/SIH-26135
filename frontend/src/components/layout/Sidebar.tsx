import React, { useEffect } from 'react';
import { NavLink } from 'react-router-dom';
import { cn } from '@/lib/utils';
import { useAuth } from '@/context/AuthContext';
import type { UserPersona, UserRole } from '@/api/types';
import { onboardingViewAuthorities } from '@/api/adminApi';
import { documentReviewerAuthorities } from '@/api/traineeDocumentApi';

export interface NavItem {
  label: string;
  to: string;
  icon: string;
  persona?: UserPersona;
  personas?: UserPersona[];
  authorities?: string[];
}

export const NAV_ITEMS: NavItem[] = [
  // Administrative & Government Role Consoles
  {
    label: 'Admin Console',
    to: '/admin/dashboard',
    icon: '🛡️',
    personas: [
      'SUPER_ADMIN',
      'GOVERNMENT_ADMIN',
      'STATE_ADMIN',
      'GOVERNMENT_OFFICER',
      'DISTRICT_OFFICER',
      'ANALYST',
      'ADMIN',
    ],
  },
  {
    label: 'Onboarding Requests',
    to: '/admin/onboarding',
    icon: '📥',
    personas: [
      'SUPER_ADMIN',
      'GOVERNMENT_ADMIN',
      'STATE_ADMIN',
      'GOVERNMENT_OFFICER',
      'DISTRICT_OFFICER',
      'ADMIN',
    ],
    authorities: onboardingViewAuthorities,
  },
  {
    label: 'User Provisioning',
    to: '/admin/users',
    icon: '👤',
    personas: [
      'SUPER_ADMIN',
      'STATE_ADMIN',
      'DISTRICT_OFFICER',
    ],
    authorities: ['role_super_admin', 'role_state_admin', 'role_district_officer'],
  },
  {
    label: 'Trainee document review',
    to: '/admin/trainee-documents',
    icon: '📄',
    personas: ['SUPER_ADMIN', 'STATE_ADMIN', 'DISTRICT_OFFICER'],
    authorities: documentReviewerAuthorities,
  },

  {
    label: 'Training Centers',
    to: '/admin/centers',
    icon: '🏢',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN'],
    authorities: ['center.manage'],
  },
  {
    label: 'Training Requirements',
    to: '/admin/training-requirements',
    icon: '📋',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN', 'STATE_ADMIN', 'DISTRICT_OFFICER'],
    authorities: ['venue.booking.review'],
  },
  {
    label: 'Venue Bookings',
    to: '/admin/venue-bookings',
    icon: '📅',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN', 'STATE_ADMIN', 'DISTRICT_OFFICER'],
    authorities: ['venue.booking.review'],
  },
  {
    label: 'Career Progression',
    to: '/admin/careers',
    icon: '📈',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN', 'STATE_ADMIN', 'DISTRICT_OFFICER'],
    authorities: ['employment.manage', 'role_state_admin', 'role_district_officer'],
  },
  {
    label: 'Government MIS',
    to: '/analytics',
    icon: '📊',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN', 'ANALYST', 'STATE_ADMIN', 'DISTRICT_OFFICER'],
  },
  {
    label: 'Communication Center',
    to: '/communication',
    icon: '✉️',
    personas: ['SUPER_ADMIN', 'GOVERNMENT_ADMIN'],
    authorities: ['communication.manage', 'survey.manage', 'system.manage'],
  },
  {
    label: 'Governance and diagnostics',
    to: '/audit',
    icon: '📋',
    authorities: ['audit.read', 'system.manage', 'system.event.read', 'system.event.manage', 'role_admin', 'role_super_admin'],
  },

  // Training Provider Persona Console
  {
    label: 'Provider Console',
    to: '/provider/dashboard',
    icon: '🏫',
    persona: 'TRAINING_PROVIDER',
  },
  {
    label: 'Training Centers',
    to: '/provider/centers',
    icon: '🏢',
    persona: 'TRAINING_PROVIDER',
    authorities: ['center.manage'],
  },
  {
    label: 'Venue Bookings',
    to: '/provider/venue-bookings',
    icon: '📅',
    persona: 'TRAINING_PROVIDER',
    authorities: ['venue.booking.request'],
  },
  {
    label: 'Training Opportunities',
    to: '/provider/training-opportunities',
    icon: '📋',
    persona: 'TRAINING_PROVIDER',
    authorities: ['venue.booking.request'],
  },
  {
    label: 'Batch Management',
    to: '/provider/batches',
    icon: '👥',
    persona: 'TRAINING_PROVIDER',
  },
  {
    label: 'Candidate Enrollment',
    to: '/provider/enrollment',
    icon: '✍️',
    persona: 'TRAINING_PROVIDER',
  },

  // Assessor Persona Console
  {
    label: 'Assessor Console',
    to: '/assessor/dashboard',
    icon: '⚖️',
    persona: 'ASSESSOR',
  },

  // Employer Persona Console
  {
    label: 'Employer Console',
    to: '/employer/dashboard',
    icon: '💼',
    persona: 'EMPLOYER',
  },
  {
    label: 'Job vacancies',
    to: '/employer/vacancies',
    icon: '📋',
    persona: 'EMPLOYER',
  },
  {
    label: 'Skills and job role catalog',
    to: '/employer/skills-catalog',
    icon: '🛠️',
    persona: 'EMPLOYER',
    authorities: ['placement.manage'],
  },
  {
    label: 'Candidate placements',
    to: '/employer/placements',
    icon: '👥',
    persona: 'EMPLOYER',
  },
  {
    label: 'Employment records',
    to: '/employer/employments',
    icon: '📂',
    persona: 'EMPLOYER',
    authorities: ['employment.manage'],
  },

  // Trainee Persona Console
  {
    label: 'Trainee Portal',
    to: '/trainee/dashboard',
    icon: '🎓',
    persona: 'TRAINEE',
  },
  {
    label: 'My Profile',
    to: '/trainee/profile',
    icon: '👤',
    persona: 'TRAINEE',
  },
  {
    label: 'My Documents',
    to: '/trainee/documents',
    icon: '📄',
    persona: 'TRAINEE',
  },
  {
    label: 'Find training',
    to: '/trainee/find-training',
    icon: '🔎',
    persona: 'TRAINEE',
  },
  {
    label: 'My Training & Attendance',
    to: '/trainee/training',
    icon: '📖',
    persona: 'TRAINEE',
  },
  {
    label: 'Jobs and applications',
    to: '/trainee/jobs',
    icon: '💼',
    persona: 'TRAINEE',
  },
  {
    label: 'DPDP Privacy & Consent',
    to: '/trainee/consent',
    icon: '🔒',
    persona: 'TRAINEE',
  },
  {
    label: 'Assessments & Certificates',
    to: '/trainee/assessments',
    icon: '📜',
    persona: 'TRAINEE',
  },
  {
    label: 'Career Journey & Surveys',
    to: '/trainee/journey',
    icon: '🚀',
    persona: 'TRAINEE',
  },
];

function resolvePersonaFromRole(roleStr: string): UserPersona | null {
  const normalized = roleStr.toUpperCase().replace(/^ROLE_/, '');
  if (['SUPER_ADMIN'].includes(normalized)) return 'SUPER_ADMIN';
  if (['GOVERNMENT_ADMIN'].includes(normalized)) return 'GOVERNMENT_ADMIN';
  if (['STATE_ADMIN'].includes(normalized)) return 'STATE_ADMIN';
  if (['GOVERNMENT_OFFICER'].includes(normalized)) return 'GOVERNMENT_OFFICER';
  if (['DISTRICT_OFFICER'].includes(normalized)) return 'DISTRICT_OFFICER';
  if (['ANALYST'].includes(normalized)) return 'ANALYST';
  if (['VERIFIER'].includes(normalized)) return 'VERIFIER';
  if (['ADMIN'].includes(normalized)) return 'SUPER_ADMIN';
  if (['TRAINING_PROVIDER', 'TP'].includes(normalized)) return 'TRAINING_PROVIDER';
  if (['ASSESSOR'].includes(normalized)) return 'ASSESSOR';
  if (['EMPLOYER'].includes(normalized)) return 'EMPLOYER';
  if (['TRAINEE'].includes(normalized)) return 'TRAINEE';
  return null;
}

interface SidebarProps {
  currentRole?: UserRole | string;
  isCollapsed?: boolean;
  isMobileOpen?: boolean;
  onCloseMobile?: () => void;
}

export function Sidebar({
  currentRole,
  isCollapsed = false,
  isMobileOpen = false,
  onCloseMobile,
}: SidebarProps): React.JSX.Element {
  const { user, activePersona, primaryPersona } = useAuth();

  // Handle ESC key to close mobile drawer
  useEffect(() => {
    if (!isMobileOpen) return;

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onCloseMobile?.();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isMobileOpen, onCloseMobile]);

  // Determine effective persona strictly to eliminate cross-role navigation leakage
  let effectivePersona: UserPersona | null = null;
  if (currentRole) {
    effectivePersona = resolvePersonaFromRole(currentRole);
  } else if (activePersona) {
    effectivePersona = activePersona;
  } else if (primaryPersona) {
    effectivePersona = primaryPersona;
  }

  // Filter items strictly by effective persona
  const visibleItems = NAV_ITEMS.filter((item) => {
    if (item.authorities && user) {
      if (!user.authorities?.some((authority) => item.authorities?.includes(authority.trim().toLowerCase()))) return false;
      if (!item.persona && !item.personas) return true;
    }
    if (effectivePersona) {
      if (item.personas) {
        return (
          item.personas.includes(effectivePersona) ||
          (effectivePersona === 'ADMIN' && item.personas.includes('SUPER_ADMIN'))
        );
      }
      return item.persona === effectivePersona;
    }
    // Standalone / unauthenticated test view: show all items
    if (!user && !currentRole) {
      return true;
    }
    return false;
  });

  const navList = (
    <ul className="flex-1 py-4 space-y-0.5 overflow-y-auto" role="list">
      {visibleItems.map((item) => (
        <li key={item.to}>
          <NavLink
            to={item.to}
            onClick={() => onCloseMobile?.()}
            className={({ isActive }) =>
              cn(
                'flex items-center gap-3 px-4 py-2.5 text-sm font-medium transition-colors',
                'hover:bg-navy-50 hover:text-navy focus:outline-none focus:ring-2 focus:ring-inset focus:ring-navy',
                isActive
                  ? 'bg-navy-50 text-navy border-l-4 border-navy font-semibold'
                  : 'text-gray-700 border-l-4 border-transparent',
              )
            }
          >
            <span aria-hidden="true" className="text-base flex-shrink-0">
              {item.icon}
            </span>
            {(!isCollapsed || isMobileOpen) && <span>{item.label}</span>}
          </NavLink>
        </li>
      ))}
    </ul>
  );

  return (
    <>
      {/* Desktop sidebar */}
      <nav
        id="main-sidebar"
        aria-label="Main navigation"
        className={cn(
          'hidden md:flex bg-white border-r border-gray-200 flex-col h-full transition-all duration-200 flex-shrink-0',
          isCollapsed ? 'w-16' : 'w-56',
        )}
      >
        {navList}
        {!isCollapsed && (
          <div className="p-4 border-t border-gray-100">
            <p className="text-xs text-gray-400 text-center">
              SIH-26135 · v1.0.0
            </p>
          </div>
        )}
      </nav>

      {/* Mobile drawer & backdrop */}
      {isMobileOpen && (
        <div className="md:hidden fixed inset-0 z-30 flex">
          {/* Backdrop */}
          <div
            className="fixed inset-0 bg-black/40 transition-opacity"
            onClick={onCloseMobile}
            aria-hidden="true"
          />

          {/* Drawer content */}
          <nav
            aria-label="Mobile navigation"
            className="relative flex flex-col w-64 max-w-[80vw] bg-white h-full shadow-xl z-40"
          >
            <div className="p-4 bg-navy text-white flex items-center justify-between">
              <span className="font-semibold text-sm">Navigation Menu</span>
              <button
                type="button"
                onClick={onCloseMobile}
                aria-label="Close menu"
                className="p-1 rounded text-white hover:bg-navy-800 focus:outline-none focus:ring-2 focus:ring-white"
              >
                ✕
              </button>
            </div>
            {navList}
            <div className="p-4 border-t border-gray-100">
              <p className="text-xs text-gray-400 text-center">
                SIH-26135 · v1.0.0
              </p>
            </div>
          </nav>
        </div>
      )}
    </>
  );
}
