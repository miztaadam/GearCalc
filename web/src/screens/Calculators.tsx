import type { CSSProperties } from 'react'
import {
  EPSILON,
  FREQUENCY_OPTIONS,
  SYRINGE_OPTIONS,
  blendLastsLabel,
  blendWarnings,
  cycleLastsLabel,
  fixed,
  formatDoseCount,
  formatMark,
  formatVolume,
  peptideLastsLabel,
  peptideWarnings,
  positiveOrNull,
  stackLastsLabel,
  stackLogRequest,
  stackWarnings,
  suggestCleanBacWater,
  trimNumber,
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
} from '../ui'
import { useMessages } from '../uiHelpers'

export type LogDoseAction = (request: LogDoseRequest) => void
/** Opens the Add Vial form prefilled, for when a vial is actually mixed or opened. */
export type AddVialAction = (name: string, totalMlInput: string, drawMl: number, frequency: FrequencyOption) => void

const countLabel = (count: number, noun: string) => (count === 1 ? `1 ${noun}` : `${count} ${noun}s`)
const joinDetail = (parts: (string | null)[]) => parts.filter(Boolean).join('  •  ')

const AddToVialsButton = ({ onClick }: { onClick: () => void }) => (
  <button type="button" className="btn outlined full" onClick={onClick}>
    <Icon name="add" size={18} /> Add to Vials
  </button>
)

const SyringeSelect = ({ value, onChange, className }: { value: SyringeOption; onChange: (s: SyringeOption) => void; className?: string }) => (
  <Select label="Syringe Size" value={value} options={SYRINGE_OPTIONS} optionLabel={(s) => s.label} onChange={onChange} className={className} />
)

function QuickChips({
  label,
  values,
  unit,
  current,
  onSelect,
}: {
  label: string
  values: string[]
  unit: string
  current: string
  onSelect: (v: string) => void
}) {
  const currentNum = positiveOrNull(current)
  return (
    <div className="chips" role="group" aria-label={label}>
      {values.map((v) => {
        const selected = currentNum !== null && Math.abs(currentNum - Number(v)) < EPSILON
        return (
          <button
            key={v}
            type="button"
            className={`chip ${selected ? 'selected' : ''}`}
            aria-pressed={selected}
            onClick={() => onSelect(v)}
          >
            {selected && <Icon name="check" size={14} />}
            {v} {unit}
          </button>
        )
      })}
    </div>
  )
}

const CONC_PRESETS = ['50', '100', '150', '200', '250', '300', '400', '500']
const VIAL_MG_PRESETS = ['2', '5', '10']
const BAC_ML_PRESETS = ['1', '2', '3']
const DOSE_MCG_PRESETS = ['100', '250', '500']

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
          activePreset={vm.activePreset}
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
          <section className="card compound" key={vm.compoundKeys[index] ?? index} style={{ '--spine': colorAt(index) } as CSSProperties}>
            <div className="row center gap8">
              <TextField
                label="Name"
                value={c.name}
                onChange={(name) => vm.updateCompound(index, { name })}
                className="grow"
              />
              {vm.compounds.length > 1 && (
                <div className="row center gap4">
                  <IconButton
                    icon="up"
                    label={`Move ${c.name.trim() || `Compound ${index + 1}`} up`}
                    disabled={index === 0}
                    onClick={() => vm.moveCompound(index, -1)}
                  />
                  <IconButton
                    icon="down"
                    label={`Move ${c.name.trim() || `Compound ${index + 1}`} down`}
                    disabled={index === vm.compounds.length - 1}
                    onClick={() => vm.moveCompound(index, 1)}
                  />
                  <IconButton
                    icon="close"
                    danger
                    label={`Remove ${c.name.trim() || `Compound ${index + 1}`}`}
                    onClick={() => vm.removeCompound(index)}
                  />
                </div>
              )}
            </div>
            <QuickChips
              label="Common concentrations"
              values={CONC_PRESETS}
              unit="mg/mL"
              current={c.conc}
              onSelect={(conc) => vm.updateCompound(index, { conc })}
            />
            <div className="row gap8">
              <DecimalField label="mg/mL" value={c.conc} onChange={(conc) => vm.updateCompound(index, { conc })} className="w1" />
              <DecimalField label="mg/week" value={c.dose} onChange={(dose) => vm.updateCompound(index, { dose })} className="w1" />
              <DecimalField label="Vial mL" value={c.vialMl} onChange={(vialMl) => vm.updateCompound(index, { vialMl })} className="w1" />
            </div>
          </section>
        ))}

        <button type="button" className="btn outlined full" onClick={vm.addCompound}>
          <Icon name="add" size={18} /> Add Compound
        </button>

        {output && (
          <SectionCard title="Cumulative draw & schedule">
            <p className="muted small">{output.totalPins} injections scheduled</p>
            {output.lines.map((line, idx) => (
              <div key={vm.compoundKeys[idx] ?? idx} className="stack gap6">
                <StackLineRow index={idx} line={line} syringe={syringe} />
                <AddToVialsButton
                  onClick={() =>
                    onAddVial(line.name.trim() || `Compound ${idx + 1}`, vm.compounds[idx]?.vialMl ?? '', line.drawMl, vm.frequency)
                  }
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
        onSelectSyringe={vm.setSyringe}
        onLogDose={() => output && onLogDose(stackLogRequest(output))}
      />
    </div>
  )
}

function StackLineRow({ index, line, syringe }: { index: number; line: CompoundLine; syringe: SyringeOption }) {
  const name = line.name.trim() || `Compound ${index + 1}`
  return (
    <div className="stack gap4">
      <div className="row center between gap8">
        <div className="row center gap8 grow">
          <ColourDot color={colorAt(index)} size={10} />
          <strong className="line-name">
            {index + 1}. {name}
          </strong>
        </div>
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
  const vialMg = positiveOrNull(peptide.vial)
  const bacMl = positiveOrNull(peptide.bac)
  const doseMcg = positiveOrNull(peptide.dose)
  const cleanBac = vialMg && doseMcg ? suggestCleanBacWater(vialMg, doseMcg, syringe) : null
  const showCleanBac = cleanBac !== null && (bacMl === null || Math.abs(cleanBac.bacMl - bacMl) > EPSILON)
  const safeName = peptide.name.trim() || 'Peptide'

  return (
    <div className="calc">
      <div className="calc-scroll">
        <PresetButtons
          title="Peptide Presets"
          nameLabel="Preset Name"
          presets={vm.presets.map((p) => ({ name: p.presetName, detail: joinDetail([`${p.dose} mcg`, peptideLastsLabel(p)]) }))}
          currentLasts={output ? vialLastsLabel(output.weeksOfSupply) : null}
          activePreset={vm.activePreset}
          unreadable={vm.unreadable}
          onSave={vm.savePreset}
          onLoad={vm.loadPreset}
          onDelete={vm.deletePreset}
        />

        <SectionCard title="Reconstitution">
          <TextField label="Name" value={peptide.name} onChange={(name) => vm.update({ name })} />
          <DecimalField label="Vial (mg)" value={peptide.vial} onChange={(vial) => vm.update({ vial })} />
          <QuickChips
            label="Common vial sizes"
            values={VIAL_MG_PRESETS}
            unit="mg"
            current={peptide.vial}
            onSelect={(vial) => vm.update({ vial })}
          />
          <DecimalField label="BAC Water (mL)" value={peptide.bac} onChange={(bac) => vm.update({ bac })} />
          <div className="chips" role="group" aria-label="Common BAC water volumes">
            {BAC_ML_PRESETS.map((v) => {
              const selected = bacMl !== null && Math.abs(bacMl - Number(v)) < EPSILON
              return (
                <button
                  key={v}
                  type="button"
                  className={`chip ${selected ? 'selected' : ''}`}
                  aria-pressed={selected}
                  onClick={() => vm.update({ bac: v })}
                >
                  {selected && <Icon name="check" size={14} />}
                  {v} mL
                </button>
              )
            })}
            {showCleanBac && (
              <button
                type="button"
                className="chip chip-suggest"
                onClick={() => vm.update({ bac: trimNumber(cleanBac.bacMl) })}
              >
                Clean mark: {trimNumber(cleanBac.bacMl)} mL → {formatMark(cleanBac.drawMl, syringe)}
              </button>
            )}
          </div>
          <DecimalField label="Dose (mcg)" value={peptide.dose} onChange={(dose) => vm.update({ dose })} />
          <QuickChips
            label="Common doses"
            values={DOSE_MCG_PRESETS}
            unit="mcg"
            current={peptide.dose}
            onSelect={(dose) => vm.update({ dose })}
          />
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
            <AddToVialsButton onClick={() => onAddVial(safeName, peptide.bac, output.drawMl, frequency)} />
          </SectionCard>
        )}
      </div>

      <ResultBar
        syringe={syringe}
        reading={output?.reading ?? null}
        segments={output ? [{ volumeMl: output.drawMl, color: 'var(--primary)' }] : []}
        problems={result.ok ? [] : result.problems}
        warnings={output ? peptideWarnings(output, syringe) : undefined}
        onSelectSyringe={(s) => vm.update({ syringeLabel: s.label })}
        onLogDose={() =>
          output &&
          onLogDose({ compound: safeName, doseAmount: peptide.dose, doseUnit: 'mcg', volumeMl: output.drawMl })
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
  const peptideNames = blend.peptides.map((p, i) => p.name.trim() || `Peptide ${i + 1}`)
  const vialName = peptideNames.join(' + ')
  const indices = blend.peptides.map((_, i) => i)
  const primaryMg = positiveOrNull(blend.peptides[blend.primaryIndex]?.mg ?? '')
  const bacMl = positiveOrNull(blend.bacWater)
  const targetDoseMcg = positiveOrNull(blend.targetDose)
  const cleanBac = primaryMg && targetDoseMcg ? suggestCleanBacWater(primaryMg, targetDoseMcg, syringe) : null
  const showCleanBac = cleanBac !== null && (bacMl === null || Math.abs(cleanBac.bacMl - bacMl) > EPSILON)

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
          activePreset={vm.activePreset}
          unreadable={vm.unreadable}
          onSave={vm.savePreset}
          onLoad={vm.loadPreset}
          onDelete={vm.deletePreset}
        />

        {blend.peptides.map((p, idx) => (
          <section
            className="card compact compound"
            key={vm.peptideKeys[idx] ?? idx}
            style={{ '--spine': colorAt(idx) } as CSSProperties}
          >
            <div className="row center gap8">
              <TextField label="Name" value={p.name} onChange={(name) => vm.updatePeptide(idx, { name })} className="w15" />
              <DecimalField label="mg" value={p.mg} onChange={(mg) => vm.updatePeptide(idx, { mg })} className="w1" />
              {blend.peptides.length > 1 && (
                <IconButton
                  icon="close"
                  danger
                  label={`Remove ${p.name.trim() || `Peptide ${idx + 1}`}`}
                  onClick={() => {
                    const remaining = blend.peptides.filter((_, i) => i !== idx)
                    if (vm.removePeptide(idx)) {
                      const nextName = remaining[0]?.name.trim() || 'Peptide 1'
                      messages.show(`Dose is now based on ${nextName}`)
                    }
                  }}
                />
              )}
            </div>
          </section>
        ))}

        <button type="button" className="btn outlined full" onClick={vm.addPeptide}>
          <Icon name="add" size={18} /> Add Peptide to Blend
        </button>

        <DecimalField label="BAC Water (mL)" value={blend.bacWater} onChange={(bacWater) => vm.update({ bacWater })} />
        <div className="chips" role="group" aria-label="Common BAC water volumes">
          {BAC_ML_PRESETS.map((v) => {
            const selected = bacMl !== null && Math.abs(bacMl - Number(v)) < EPSILON
            return (
              <button
                key={v}
                type="button"
                className={`chip ${selected ? 'selected' : ''}`}
                aria-pressed={selected}
                onClick={() => vm.update({ bacWater: v })}
              >
                {selected && <Icon name="check" size={14} />}
                {v} mL
              </button>
            )
          })}
          {showCleanBac && (
            <button
              type="button"
              className="chip chip-suggest"
              onClick={() => vm.update({ bacWater: trimNumber(cleanBac.bacMl) })}
            >
              Clean mark: {trimNumber(cleanBac.bacMl)} mL → {formatMark(cleanBac.drawMl, syringe)}
            </button>
          )}
        </div>

        <div className="row gap10">
          <Select
            label="Dose based on"
            value={blend.primaryIndex}
            options={indices}
            optionLabel={(i) => peptideNames[i] || 'Select'}
            onChange={(primaryIndex) => vm.update({ primaryIndex })}
            className="w12"
          />
          <DecimalField label="Dose (mcg)" value={blend.targetDose} onChange={(targetDose) => vm.update({ targetDose })} className="w1" />
        </div>
        <QuickChips
          label="Common target doses"
          values={DOSE_MCG_PRESETS}
          unit="mcg"
          current={blend.targetDose}
          onSelect={(targetDose) => vm.update({ targetDose })}
        />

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
              <div className="row center gap8" key={vm.peptideKeys[idx] ?? idx}>
                <ColourDot color={colorAt(idx)} />
                <div className="grow">
                  <div className="strong">{line.name.trim() || `Peptide ${idx + 1}`}</div>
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
        warnings={output ? blendWarnings(output, syringe) : undefined}
        onSelectSyringe={(s) => vm.update({ syringeLabel: s.label })}
        onLogDose={() => {
          if (!output) return
          const basis = peptideNames[blend.primaryIndex] ?? 'Peptide 1'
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
