import type { CSSProperties } from 'react'
import {
  FREQUENCY_OPTIONS,
  SYRINGE_OPTIONS,
  blendLastsLabel,
  cycleLastsLabel,
  fixed,
  formatDoseCount,
  formatMark,
  formatVolume,
  peptideLastsLabel,
  stackLastsLabel,
  stackLogRequest,
  stackWarnings,
  vialLastsLabel,
  type CompoundLine,
  type FrequencyOption,
  type LogDoseRequest,
  type SyringeOption,
} from '../logic/dose'
import { colorAt, type Blend, type Peptide, type Stack } from '../state'
import {
  ColourDot,
  DecimalField,
  Icon,
  IconButton,
  PresetButtons,
  ResultBar,
  SectionCard,
  Select,
  TextField,
  useMessages,
} from '../ui'

export type LogDoseAction = (request: LogDoseRequest) => void
/** Opens the Add Vial form prefilled, for when a vial is actually mixed or opened. */
export type AddVialAction = (name: string, totalMlInput: string, drawMl: number, frequency: FrequencyOption) => void

const countLabel = (count: number, noun: string) => (count === 1 ? `1 ${noun}` : `${count} ${noun}s`)
const joinDetail = (parts: (string | null)[]) => parts.filter(Boolean).join('  •  ')

const AddToVialsButton = ({ onClick }: { onClick: () => void }) => (
  <button className="btn outlined full" onClick={onClick}>
    <Icon name="add" size={18} /> Add to Vials
  </button>
)

const SyringeSelect = ({ value, onChange, className }: { value: SyringeOption; onChange: (s: SyringeOption) => void; className?: string }) => (
  <Select label="Syringe Size" value={value} options={SYRINGE_OPTIONS} optionLabel={(s) => s.label} onChange={onChange} className={className} />
)

const CONC_PRESETS = ['50', '100', '150', '200', '250', '300', '400', '500']

// ────────────────────────────────────────────────
// Oil Stack
// ────────────────────────────────────────────────

export function StackScreen({ vm, onLogDose, onAddVial }: { vm: Stack; onLogDose: LogDoseAction; onAddVial: AddVialAction }) {
  const { result, syringe } = vm
  const output = result.ok ? result.value : null

  return (
    <div className="calc">
      <div className="calc-scroll">
        <PresetButtons
          title="Stack Presets"
          nameLabel="Preset Name (e.g. Winter Bulk)"
          presets={vm.presets.map((p) => ({
            name: p.cycleName,
            detail: joinDetail([countLabel(p.compounds.length, 'compound'), cycleLastsLabel(p)]),
          }))}
          currentLasts={output ? stackLastsLabel(output) : null}
          unreadable={vm.unreadable}
          onSave={vm.savePreset}
          onLoad={vm.loadPreset}
          onDelete={vm.deletePreset}
        />

        <SyringeSelect value={syringe} onChange={vm.setSyringe} />

        <div className="row gap10">
          <Select
            label="Schedule"
            value={vm.frequency}
            options={FREQUENCY_OPTIONS}
            optionLabel={(f) => f.label}
            onChange={vm.setFrequency}
            className="w2"
          />
          <DecimalField label="Weeks" value={vm.cycleWeeks} onChange={vm.setCycleWeeks} className="w1" />
        </div>

        {vm.compounds.map((c, index) => (
          <section className="card compound" key={index} style={{ '--spine': colorAt(index) } as CSSProperties}>
            <div className="row center gap8">
              <TextField
                label="Name"
                value={c.name}
                onChange={(name) => vm.updateCompound(index, { name })}
                className="grow"
              />
              {vm.compounds.length > 1 && (
                <IconButton icon="close" danger label={`Remove ${c.name}`} onClick={() => vm.removeCompound(index)} />
              )}
            </div>
            <div className="chips" role="group" aria-label="Common concentrations">
              {CONC_PRESETS.map((p) => (
                <button
                  key={p}
                  className={`chip ${c.conc === p ? 'selected' : ''}`}
                  aria-pressed={c.conc === p}
                  onClick={() => vm.updateCompound(index, { conc: p })}
                >
                  {c.conc === p && <Icon name="check" size={14} />}
                  {p} mg/mL
                </button>
              ))}
            </div>
            <div className="row gap8">
              <DecimalField label="mg/mL" value={c.conc} onChange={(conc) => vm.updateCompound(index, { conc })} className="w1" />
              <DecimalField label="mg/week" value={c.dose} onChange={(dose) => vm.updateCompound(index, { dose })} className="w1" />
              <DecimalField label="Vial mL" value={c.vialMl} onChange={(vialMl) => vm.updateCompound(index, { vialMl })} className="w1" />
            </div>
          </section>
        ))}

        <button className="btn outlined full" onClick={vm.addCompound}>
          <Icon name="add" size={18} /> Add Compound
        </button>

        {output && (
          <SectionCard title="Cumulative draw & schedule">
            <p className="muted small">{output.totalPins} injections scheduled</p>
            {output.lines.map((line, idx) => (
              <div key={idx} className="stack gap6">
                <StackLineRow index={idx} line={line} syringe={syringe} />
                <AddToVialsButton
                  onClick={() => onAddVial(line.name, vm.compounds[idx]?.vialMl ?? '', line.drawMl, vm.frequency)}
                />
              </div>
            ))}
          </SectionCard>
        )}
      </div>

      <ResultBar
        syringe={syringe}
        reading={output?.total ?? null}
        segments={(output?.lines ?? []).map((l, i) => ({ volumeMl: l.drawMl, color: colorAt(i) }))}
        problems={result.ok ? [] : result.problems}
        warnings={output ? stackWarnings(output, syringe) : undefined}
        onLogDose={() => output && onLogDose(stackLogRequest(output))}
      />
    </div>
  )
}

function StackLineRow({ index, line, syringe }: { index: number; line: CompoundLine; syringe: SyringeOption }) {
  return (
    <div className="stack gap4">
      <div className="row center between">
        <strong className="grow line-name">
          {index + 1}. {line.name}
        </strong>
        <div className="pull-to">
          <span className="tiny muted">Pull to</span>
          <span className="pull-volume">{formatVolume(line.reading.exactMl, syringe)}</span>
          <span className="tiny muted">Nearest mark {formatMark(line.reading.markMl, syringe)}</span>
        </div>
      </div>
      <p className="muted small">
        +{fixed(line.drawMl, 3)} mL • ~{fixed(line.weeksOfSupply, 1)} wks • {line.vialsForCycle} vial(s) for cycle
      </p>
      <p className="muted small">
        Target {fixed(line.pinMg, 1)} mg, at nearest mark {fixed(line.markDeliveredMg, 1)} mg
      </p>
    </div>
  )
}

// ────────────────────────────────────────────────
// Peptide
// ────────────────────────────────────────────────

export function PeptideScreen({ vm, onLogDose, onAddVial }: { vm: Peptide; onLogDose: LogDoseAction; onAddVial: AddVialAction }) {
  const { peptide, result, syringe, frequency } = vm
  const output = result.ok ? result.value : null

  return (
    <div className="calc">
      <div className="calc-scroll">
        <PresetButtons
          title="Peptide Presets"
          nameLabel="Preset Name"
          presets={vm.presets.map((p) => ({ name: p.presetName, detail: joinDetail([`${p.dose} mcg`, peptideLastsLabel(p)]) }))}
          currentLasts={output ? vialLastsLabel(output.weeksOfSupply) : null}
          unreadable={vm.unreadable}
          onSave={vm.savePreset}
          onLoad={vm.loadPreset}
          onDelete={vm.deletePreset}
        />

        <SectionCard title="Reconstitution">
          <TextField label="Name" value={peptide.name} onChange={(name) => vm.update({ name })} />
          <DecimalField label="Vial (mg)" value={peptide.vial} onChange={(vial) => vm.update({ vial })} />
          <DecimalField label="BAC Water (mL)" value={peptide.bac} onChange={(bac) => vm.update({ bac })} />
          <DecimalField label="Dose (mcg)" value={peptide.dose} onChange={(dose) => vm.update({ dose })} />
          <SyringeSelect value={syringe} onChange={(s) => vm.update({ syringeLabel: s.label })} />
          <Select
            label="Injection Frequency"
            value={frequency}
            options={FREQUENCY_OPTIONS}
            optionLabel={(f) => f.label}
            onChange={(f) => vm.update({ frequencyLabel: f.label })}
          />
        </SectionCard>

        {output && (
          <SectionCard title="Details">
            <p className="accent strong">{vialLastsLabel(output.weeksOfSupply)}</p>
            <p>
              Nearest mark {formatMark(output.reading.markMl, syringe)} gives {fixed(output.markDoseMcg, 0)} mcg
            </p>
            <p className="muted">
              {fixed(output.concMcgPerMl, 0)} mcg/mL • {formatDoseCount(output.dosesInVial)} in vial
            </p>
            <AddToVialsButton onClick={() => onAddVial(peptide.name, peptide.bac, output.drawMl, frequency)} />
          </SectionCard>
        )}
      </div>

      <ResultBar
        syringe={syringe}
        reading={output?.reading ?? null}
        segments={output ? [{ volumeMl: output.drawMl, color: 'var(--primary)' }] : []}
        problems={result.ok ? [] : result.problems}
        onLogDose={() =>
          output &&
          onLogDose({ compound: peptide.name, doseAmount: peptide.dose, doseUnit: 'mcg', volumeMl: output.drawMl })
        }
      />
    </div>
  )
}

// ────────────────────────────────────────────────
// Blend
// ────────────────────────────────────────────────

export function BlendScreen({ vm, onLogDose, onAddVial }: { vm: Blend; onLogDose: LogDoseAction; onAddVial: AddVialAction }) {
  const messages = useMessages()
  const { blend, result, syringe, frequency } = vm
  const output = result.ok ? result.value : null
  const vialName = blend.peptides.map((p) => p.name).join(' + ')
  const indices = blend.peptides.map((_, i) => i)

  return (
    <div className="calc">
      <div className="calc-scroll">
        <PresetButtons
          title="Blend Presets"
          nameLabel="Blend Preset Name"
          presets={vm.presets.map((p) => ({
            name: p.presetName,
            detail: joinDetail([countLabel(p.peptides.length, 'peptide'), blendLastsLabel(p)]),
          }))}
          currentLasts={output ? vialLastsLabel(output.weeksOfSupply) : null}
          unreadable={vm.unreadable}
          onSave={vm.savePreset}
          onLoad={vm.loadPreset}
          onDelete={vm.deletePreset}
        />

        {blend.peptides.map((p, idx) => (
          <section className="card compact compound" key={idx} style={{ '--spine': colorAt(idx) } as CSSProperties}>
            <div className="row center gap8">
              <TextField label="Name" value={p.name} onChange={(name) => vm.updatePeptide(idx, { name })} className="w15" />
              <DecimalField label="mg" value={p.mg} onChange={(mg) => vm.updatePeptide(idx, { mg })} className="w1" />
              {blend.peptides.length > 1 && (
                <IconButton
                  icon="close"
                  danger
                  label={`Remove ${p.name}`}
                  onClick={() => {
                    const remaining = blend.peptides.filter((_, i) => i !== idx)
                    if (vm.removePeptide(idx)) messages.show(`Dose is now based on ${remaining[0]?.name ?? ''}`)
                  }}
                />
              )}
            </div>
          </section>
        ))}

        <button className="btn outlined full" onClick={vm.addPeptide}>
          <Icon name="add" size={18} /> Add Peptide to Blend
        </button>

        <DecimalField label="BAC Water (mL)" value={blend.bacWater} onChange={(bacWater) => vm.update({ bacWater })} />

        <div className="row gap10">
          <Select
            label="Dose based on"
            value={blend.primaryIndex}
            options={indices}
            optionLabel={(i) => blend.peptides[i]?.name || 'Select'}
            onChange={(primaryIndex) => vm.update({ primaryIndex })}
            className="w12"
          />
          <DecimalField label="Dose (mcg)" value={blend.targetDose} onChange={(targetDose) => vm.update({ targetDose })} className="w1" />
        </div>

        <SyringeSelect value={syringe} onChange={(s) => vm.update({ syringeLabel: s.label })} />
        <Select
          label="Injection Frequency"
          value={frequency}
          options={FREQUENCY_OPTIONS}
          optionLabel={(f) => f.label}
          onChange={(f) => vm.update({ frequencyLabel: f.label })}
        />

        {output && (
          <SectionCard title="Blend details">
            <div className="row between">
              <span>Doses in vial:</span>
              <strong>{formatDoseCount(output.dosesInVial)}</strong>
            </div>
            <div className="row between">
              <span>Vial lasts:</span>
              <strong className="accent">{fixed(output.weeksOfSupply, 1)} weeks</strong>
            </div>
            <hr />
            {output.lines.map((line, idx) => (
              <div className="row center gap8" key={idx}>
                <ColourDot color={colorAt(idx)} />
                <div className="grow">
                  <div className="strong">{line.name}</div>
                  <div className="muted small">{fixed(line.concMcgPerMl, 0)} mcg/mL</div>
                </div>
                <div className="align-end">
                  <div className="strong big">{fixed(line.deliveredMcg, 1)} mcg</div>
                  <div className="muted small">{fixed(line.markDeliveredMcg, 1)} mcg at mark</div>
                </div>
              </div>
            ))}
            <AddToVialsButton onClick={() => onAddVial(vialName, blend.bacWater, output.drawMl, frequency)} />
          </SectionCard>
        )}
      </div>

      <ResultBar
        syringe={syringe}
        reading={output?.reading ?? null}
        segments={output ? [{ volumeMl: output.drawMl, color: 'var(--primary)' }] : []}
        problems={result.ok ? [] : result.problems}
        onLogDose={() => {
          if (!output) return
          const basis = blend.peptides[blend.primaryIndex]?.name ?? ''
          onLogDose({
            compound: `${vialName} (by ${basis})`,
            doseAmount: blend.targetDose,
            doseUnit: 'mcg',
            volumeMl: output.drawMl,
            vialName,
          })
        }}
      />
    </div>
  )
}
