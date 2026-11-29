import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { listProvisionedUsers, listUsers, provisionAssessor, provisionGovernmentAdmin, type AdminUserResponse } from '@/api/adminApi';
import { getRegistrationReferenceData, type RegistrationReferenceData } from '@/api/registrationApi';
import type { ApiError } from '@/api/types';
import { Modal } from '@/components/common/Modal';
import { StateDistrictFields } from '@/components/common/StateDistrictFields';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { useAuth } from '@/context/AuthContext';

const roles = { district_officer: 'District Officer', state_admin: 'State Admin', assessor: 'Assessor' } as const;
type ProvisioningRole = keyof typeof roles;

export function AdminUsersPage() {
  const { user, hasRole } = useAuth();
  const superAdmin = hasRole('ROLE_super_admin');
  const stateAdmin = hasRole('ROLE_state_admin');
  const districtOfficer = hasRole('ROLE_district_officer');
  const allowedRoles: ProvisioningRole[] = superAdmin ? ['district_officer', 'state_admin', 'assessor']
    : stateAdmin ? ['district_officer', 'assessor'] : districtOfficer ? ['assessor'] : [];
  const [users, setUsers] = useState<AdminUserResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [directoryError, setDirectoryError] = useState('');
  const [success, setSuccess] = useState('');
  const [formOpen, setFormOpen] = useState(false);

  const refresh = useCallback(async () => {
    setLoading(true);
    setDirectoryError('');
    try {
      setUsers(await (superAdmin ? listUsers() : listProvisionedUsers()));
    } catch (error) {
      setDirectoryError((error as ApiError).message || 'Unable to load the user directory.');
    } finally {
      setLoading(false);
    }
  }, [superAdmin, user?.id]);

  useEffect(() => { void refresh(); }, [refresh]);

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b pb-4">
        <div>
          <h1 className="text-2xl font-bold text-navy">User Accounts &amp; Role Provisioning</h1>
          {!superAdmin && <p className="mt-1 text-sm text-slate-600">Accounts you provisioned</p>}
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="button" className="btn-secondary" disabled={loading} onClick={() => void refresh()}>Refresh</button>
          {allowedRoles.length > 0 && <button type="button" className="btn-primary" onClick={() => {
            setSuccess('');
            setFormOpen(true);
          }}>+ Provision Privileged User</button>}
        </div>
      </header>
      {success && <p role="status" className="rounded-md border border-green-200 bg-green-50 p-3 text-sm text-green-900">{success}</p>}
      {directoryError && <p role="alert" className="form-error">{directoryError}</p>}
      {loading ? <LoadingSpinner label="Loading user directory" /> : users.length > 0 ? (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
          <table className="w-full text-left text-sm" aria-label="User directory">
            <thead className="bg-slate-50 text-slate-700">
              <tr>{['User ID', 'Username', 'Email address', 'Status', 'Last login', 'Created'].map(label => (
                <th key={label} scope="col" className="px-4 py-3 font-semibold">{label}</th>
              ))}</tr>
            </thead>
            <tbody className="divide-y divide-slate-200">
              {users.map(account => (
                <tr key={account.id}>
                  <td className="px-4 py-3 text-slate-600">#{account.id}</td>
                  <th scope="row" className="px-4 py-3 font-medium">{account.username}</th>
                  <td className="px-4 py-3">{account.email}</td>
                  <td className="px-4 py-3">
                    <span className={`rounded-full px-2 py-1 text-xs font-semibold ${account.userStatusId === 2
                      ? 'bg-green-100 text-green-900' : 'bg-slate-100 text-slate-700'}`}>
                      {account.userStatusCode ?? 'Unknown'}
                    </span>
                  </td>
                  <td className="whitespace-nowrap px-4 py-3 text-slate-600">
                    {account.lastLoginAt ? new Date(account.lastLoginAt).toLocaleString('en-IN') : 'Never'}
                  </td>
                  <td className="whitespace-nowrap px-4 py-3 text-slate-600">{new Date(account.createdAt).toLocaleDateString('en-IN')}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : !directoryError && <p className="card text-sm text-slate-600">No user records found.</p>}
      {formOpen && allowedRoles.length > 0 && (
        <ProvisionUserForm allowedRoles={allowedRoles} assignedState={stateAdmin ? user?.stateId ?? 0 : undefined}
          onClose={() => setFormOpen(false)} onCreated={(account, role) => {
            setSuccess(`${roles[role]} “${account.username}” created.`);
            setFormOpen(false);
            void refresh();
          }} />
      )}
    </div>
  );
}

function ProvisionUserForm({ allowedRoles, assignedState, onClose, onCreated }: {
  allowedRoles: ProvisioningRole[]; assignedState?: number;
  onClose: () => void; onCreated: (account: AdminUserResponse, role: ProvisioningRole) => void;
}) {
  const [role, setRole] = useState(allowedRoles[0]);
  const [location, setLocation] = useState({ stateId: 0, districtId: 0 });
  const [reference, setReference] = useState<RegistrationReferenceData | null>(null);
  const [locationError, setLocationError] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const assessor = role === 'assessor';
  const lockState = role === 'district_officer' && assignedState != null;
  const stateId = lockState ? assignedState : location.stateId;
  const districtId = location.districtId;
  const locationAvailable = reference != null && !locationError;
  const ready = assessor || (locationAvailable && stateId > 0 && (role === 'state_admin' || districtId > 0));

  const loadLocations = useCallback(async () => {
    setLocationError(false);
    try {
      const data = await getRegistrationReferenceData();
      if (!data.states.length || !data.districts.length) setLocationError(true);
      else setReference(data);
    } catch {
      setLocationError(true);
    }
  }, []);
  useEffect(() => { void loadLocations(); }, [loadLocations]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !ready) return;
    const form = new FormData(event.currentTarget);
    const payload = {
      username: String(form.get('username')).trim(),
      email: String(form.get('email')).trim(),
      password: String(form.get('password')),
      stateId: stateId || undefined,
      districtId: role === 'state_admin' ? undefined : districtId || undefined,
    };
    setPending(true);
    setError('');
    try {
      const account = role === 'assessor' ? await provisionAssessor(payload)
        : await provisionGovernmentAdmin({ ...payload, roleCode: role });
      onCreated(account, role);
    } catch (failure) {
      setError((failure as ApiError).message || 'Unable to create the account.');
    } finally {
      setPending(false);
    }
  }

  return (
    <Modal open title="Provision Privileged User Account" onClose={() => { if (!pending) onClose(); }}>
      <form onSubmit={submit} className="space-y-4 p-6">
        <label className="form-label" htmlFor="provisioning-role">Role Classification</label>
        <select id="provisioning-role" className="form-input" value={role} disabled={pending} onChange={(event) => {
          setRole(event.target.value as ProvisioningRole);
          setLocation({ stateId: 0, districtId: 0 });
          setError('');
        }}>
          {allowedRoles.map(code => <option key={code} value={code}>{roles[code]}</option>)}
        </select>
        <label className="form-label">Username *
          <input className="form-input" name="username" autoComplete="off" required minLength={3} maxLength={80} />
        </label>
        <label className="form-label">Email address *
          <input className="form-input" name="email" type="email" autoComplete="off" required maxLength={255} />
        </label>
        <label className="form-label">Password *
          <input className="form-input" name="password" type="password" autoComplete="new-password" required minLength={8} maxLength={100} />
        </label>
        {assessor && <p className="text-sm text-slate-600">You can select any district for an assessor.</p>}
        <div className="grid gap-3 sm:grid-cols-2">
          <StateDistrictFields prefix={assessor ? 'assessor' : 'officer'} reference={reference}
            stateId={stateId} districtId={districtId} disabled={!locationAvailable || pending}
            stateLocked={lockState} required={!assessor} showDistrict={role !== 'state_admin'}
            onChange={(nextState, nextDistrict) => setLocation({ stateId: nextState, districtId: nextDistrict })} />
        </div>
        {locationError && <p role="alert" className="form-error">Unable to load locations.{' '}
          <button type="button" className="underline" onClick={() => void loadLocations()}>Retry</button>
        </p>}
        {error && <p role="alert" className="form-error">{error}</p>}
        <div className="flex justify-end gap-2">
          <button type="button" className="btn-secondary" disabled={pending} onClick={onClose}>Cancel</button>
          <button type="submit" className="btn-primary" disabled={pending || !ready}>Create {roles[role]}</button>
        </div>
      </form>
    </Modal>
  );
}
