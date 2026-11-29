import { type FormEvent } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { addTraineePayChange, getTraineeEmploymentOptions, type EmploymentPeriod } from '@/api/traineeApi';
import { Modal } from '@/components/common/Modal';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';

function todayInIndia() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata', dateStyle: 'short' }).format(new Date());
}

export function canRecordPayChange(period: EmploymentPeriod) {
  return period.verificationStatus !== 'REJECTED' && !!period.startDate && period.startDate < todayInIndia()
    && (!period.endDate || period.endDate > period.startDate);
}

export function TraineePayChangeForm({ period, traineeId, onClose, onSaved }: {
  period: EmploymentPeriod; traineeId: number; onClose: () => void; onSaved: () => Promise<void>;
}) {
  const options = useQuery({
    queryKey: ['trainee', 'employment-options', traineeId],
    queryFn: ({ signal }) => getTraineeEmploymentOptions(signal),
  });
  const change = useMutation({
    mutationFn: (form: FormData) => addTraineePayChange(period.id, {
      effectiveFrom: String(form.get('effectiveFrom')),
      pay: Number(form.get('pay')),
      payFrequencyId: Number(form.get('payFrequency')),
    }),
    onSuccess: onSaved,
  });
  const today = todayInIndia();
  const lastDay = period.endDate && period.endDate < today ? period.endDate : today;
  const firstDay = new Date(`${period.startDate}T00:00:00Z`);
  firstDay.setUTCDate(firstDay.getUTCDate() + 1);
  const primary = period.relatedTraining?.find(training => training.primary);
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!change.isPending) change.mutate(new FormData(event.currentTarget));
  };

  return (
    <Modal open title="Record pay change" onClose={() => { if (!change.isPending) onClose(); }}>
      {options.isPending ? <LoadingSpinner label="Loading pay frequencies" /> : options.isError ? (
        <ErrorState error={options.error} title="Unable to load pay frequencies" onRetry={() => void options.refetch()} />
      ) : (
        <form className="space-y-3" onSubmit={submit}>
          <div>
            <p className="font-semibold text-navy">{period.jobRole || period.employer || 'Employment record'}</p>
            {primary && <p className="text-sm text-slate-600">Primary training for MIS · {primary.name}</p>}
          </div>
          <label className="form-label">Effective date
            <input className="form-input" name="effectiveFrom" type="date" required
              min={firstDay.toISOString().slice(0, 10)} max={lastDay} />
          </label>
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="form-label">New pay in INR
              <input className="form-input" name="pay" type="number" min="0" max="9999999999.99" step="0.01" required />
            </label>
            <label className="form-label">Pay frequency
              <select className="form-input" name="payFrequency" required defaultValue={period.payFrequencyId ?? ''}>
                <option value="">Select pay frequency</option>
                {options.data.payFrequencies.map(item => <option key={item.id} value={item.id}>{item.label}</option>)}
              </select>
            </label>
          </div>
          {change.isError && <p role="alert" className="form-error">{change.error.message}</p>}
          <div className="flex justify-end gap-2">
            <button type="button" className="btn-secondary" disabled={change.isPending} onClick={onClose}>Cancel</button>
            <button type="submit" className="btn-primary" disabled={change.isPending}>
              {change.isPending ? 'Saving…' : 'Save pay change'}
            </button>
          </div>
        </form>
      )}
    </Modal>
  );
}
