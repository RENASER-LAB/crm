import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { errorMessage } from '../presentation';
import { Account, Metrics } from '../types';
import { MetricasApi } from './metricas-api';
import { countLabel, knownCostNote, lastDays, latencyLabel, money, operationLabels, totalCostLabel } from './presentacion';

/** Panel de solo lectura (T042). No escribe nada ni guarda datos fuera de memoria. */
@Component({
  selector: 'renaser-metricas',
  imports: [DatePipe, FormsModule],
  templateUrl: './metricas.html',
})
export class MetricasPanel {
  private readonly api = inject(MetricasApi);
  readonly accounts = input<Account[]>([]);
  readonly accountId = input('');
  readonly accountChange = output<string>();
  readonly expired = output<void>();
  readonly metrics = signal<Metrics | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');
  readonly days = signal(30);
  readonly count = countLabel;
  readonly latency = latencyLabel;
  readonly money = money;
  readonly totalCost = totalCostLabel;
  readonly costNote = knownCostNote;
  readonly operationLabels = operationLabels;
  private request = 0;

  private readonly reload = effect(() => {
    const accountId = this.accountId();
    this.days();
    untracked(() => {
      this.metrics.set(null);
      if (accountId) void this.load();
    });
  });

  async load(): Promise<void> {
    const accountId = this.accountId();
    if (!accountId) return;
    const request = ++this.request;
    const period = lastDays(this.days(), Date.now());
    this.loading.set(true);
    this.error.set('');
    try {
      const metrics = await this.api.get(accountId, period.desde, period.hasta);
      if (request === this.request && accountId === this.accountId()) this.metrics.set(metrics);
    } catch (error) {
      if (request !== this.request) return;
      this.error.set(errorMessage(error));
      if (error instanceof HttpErrorResponse && error.status === 401) this.expired.emit();
    } finally {
      if (request === this.request) this.loading.set(false);
    }
  }

  entries(record: Record<string, number> | undefined): [string, number][] {
    return Object.entries(record ?? {}).sort((a, b) => b[1] - a[1]);
  }
}
