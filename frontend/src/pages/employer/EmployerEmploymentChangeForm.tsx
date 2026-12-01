import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { recordEmployerEmploymentChange, type EmployerEmployment, type EmploymentChangeType } from '@/api/employerApi';
import { getRegistrationReferenceData } from '@/api/registrationApi';
import { Modal } from '@/components/common/Modal';
import { StateDistrictFields } from '@/components/common/StateDistrictFields';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { EmployerFormError, indiaToday } from './EmployerUi';

export function EmployerEmploymentChangeForm({ job, action, onClose, onSaved }: {
  job: EmployerEmployment;
  action: 'role' | 'location';
  onClose: () => void;
  onSaved: () => Promise<void>;
}) {
  const location = action === 'location';
  const [stateId, setStateId] = useState(job.workStateId ?? 0);
  const [districtId, setDistrictId] = useState(job.workDistrictId ?? 0);
  const geography = useQuery({
    queryKey: ['registration-reference-data'],
    queryFn: getRegistrationReferenceData,
    enabled: location,
  });
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const common = {
        effectiveDate: String(form.get('effectiveDate')),
        message: String(form.get('message') ?? '').trim() || undefined,
      };
      return recordEmployerEmploymentChange(job.id, location
        ? { ...common, type: 'LOCATION_CHANGE', stateId, districtId }
        : { ...common, type: form.get('type') as EmploymentChangeType, jobTitle: String(form.get('jobTitle')).trim() });
    },
    onSuccess: onSaved,
  });
  return <Modal open title={location ? 'Change work location' : 'Change job role'} onClose={() => { if (!save.isPending) onClose(); }}>
    <div className="space-y-4 p-6">
      <p className="font-semibold text-navy">{job.candidate}<DocumentVerifiedTick verified={job.documentsVerified} /></p>
      {location && geography.isPending ? <LoadingSpinner label="Loading states and districts" />
        : location && geography.isError ? <ErrorState title="Unable to load work locations" error={geography.error}
          onRetry={() => void geography.refetch()} />
          : <form className="space-y-4" onSubmit={event => {
            event.preventDefault();
            if (!save.isPending) save.mutate(new FormData(event.currentTarget));
          }}>
            <fieldset className="space-y-3" disabled={save.isPending}>
              {location
                ? <div className="grid gap-3 sm:grid-cols-2">
                  <StateDistrictFields prefix="employment-location" stateId={stateId} districtId={districtId}
                    reference={geography.data ?? null} required onChange={(state, district) => {
                      setStateId(state); setDistrictId(district);
                    }} />
                </div>
                : <>
                  <label className="form-label">Change type
                    <select className="form-input" name="type" defaultValue="ROLE_CHANGE" required>
                      <option value="PROMOTION">Promotion</option>
                      <option value="DEMOTION">Demotion</option>
                      <option value="ROLE_CHANGE">Other role change</option>
                    </select>
                  </label>
                  <label className="form-label">New job title
                    <input className="form-input" name="jobTitle" type="text" maxLength={160} required />
                  </label>
                </>}
              <label className="form-label">Effective date
                <input className="form-input" name="effectiveDate" type="date" min={job.startedOn} max={indiaToday()}
                  defaultValue={indiaToday()} required />
              </label>
              <label className="form-label">Message to trainee (optional)
                <textarea className="form-input" name="message" rows={3} maxLength={1000} />
              </label>
            </fieldset>
            <p className="text-sm text-slate-700">The trainee will see the change and your message in Career Journey.</p>
            {save.isError && <EmployerFormError error={save.error} />}
            <button type="submit" className="btn-primary" disabled={save.isPending}>{save.isPending ? 'Saving…' : 'Save change'}</button>
          </form>}
    </div>
  </Modal>;
}
