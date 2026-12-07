InflowEstimationAlgo
--------------------

Exec Class: decodes.cwms.algo.InflowEstimationAlgo

The "InflowEstimationAlgo" algorithm estimates inflow over an aggregate period by combining period-average release,
the period change in storage (as a rate), and any additional outflow series configured for the project.

Conceptually:
  Inflow = Average(Release) + d(Storage)/dt + Sum(Average(Additional Outflows))

Important Notes:

* The output time series must be a CWMS average series with a regular interval and a non-zero duration.
* The algorithm writes only at the end of an aggregate period aligned to the output time series' interval and offset.
* When using tailwater-to-release or stage-to-storage conversions, you must supply appropriate rating specifications.


**Inputs**

.. csv-table::
    :header: "Role Name", "Description", "Units"
    :widths: 25, 60, 15

    "tailwaterStage", "Optional tailwater stage series. If provided, also set ``tailwaterToReleaseRating``. Example: ``<LOC>.Elev-Tailwater.Inst.0.0.<SOURCE>``.", "Rating input units"
    "releaseFlow", "Optional direct release flow series. Example: ``<LOC>.Flow-Out.Inst.0.0.<SOURCE>``.", "cms"
    "poolStage", "Pool elevation series. If provided, also set ``stagePoolStorageRating``.", "Rating input units"
    "storageVolume", "Alternative to stage input. Direct storage series (volume).", "m3"
    "additionalOutflow1-6", "Optional additional outflows. Example: ``<LOC>.Flow-<PURPOSE>.Inst.0.0.<SOURCE>``.", "cms"

**Outputs**

.. csv-table::
    :header: "Role Name", "Description", "Units"
    :widths: 25, 60, 15

    "inflow", "Period inflow rate.", "cms"

**Properties**

.. csv-table::
    :header: "Property Name", "Description", "Example"
    :widths: 25, 40, 35

    "tailwaterToReleaseRating", "Rating spec for converting tailwater stage to release flow.", "BLUO.Stage;Flow.Linear.USGS-NWIS"
    "stagePoolStorageRating", "Rating spec for converting pool elevation to storage.", "BLU.Elev-Forebay;Stor.Standard.CENWP"


Behavior and Requirements
~~~~~~~~~~~~~~~~~~~~~~~~~

Validation
^^^^^^^^^^

The algorithm checks:

- Output time series must be CWMS (CwmsTsId), with:
  - ParamType = AVE (average)
  - Regular interval (no irregular outputs)
  - Non-zero duration (e.g., 1Hour, 1Day)
- Provide ``storageVolume`` or ``poolStage`` with ``stagePoolStorageRating``.
- Release is optional. Configure ``releaseFlow`` or ``tailwaterStage`` with ``tailwaterToReleaseRating``.
  With only direct storage configured, inflow is the storage change divided by the duration in seconds.
- If both sources for a term are configured, the stage source takes precedence, including during data gaps.

Aggregation window and boundaries
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

- Aggregation type: Aggregating
- Framework time slices default to lower bound closed and upper bound open unless the computation
  overrides ``aggLowerBoundClosed`` or ``aggUpperBoundClosed``. The storage calculation separately
  uses both endpoints of the output-duration window.
- Output is set only when the current time aligns with the output series interval and offset.

Units and ratings
^^^^^^^^^^^^^^^^^

- poolStage -> rated to storage using ``stagePoolStorageRating`` (dependent units expected as m^3).
- tailwaterStage -> rated to release using ``tailwaterToReleaseRating`` (dependent units expected as a flow unit, e.g., cms).
- Direct inputs are converted to their own CWMS storage units. Use ``m3`` for direct storage and ``cms`` for direct flows.
- Storage-based holdout term d(Storage)/dt is converted to a flow rate using the aggregate period duration.

Insufficient data
^^^^^^^^^^^^^^^^^

If there are not enough samples within the period to perform averaging or endpoint interpolation, the algorithm will
skip output for that period.


How data averaging works
~~~~~~~~~~~~~~~~~~~~~~~~

Flow averaging (time-weighted stepped, end-of-period)
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

Release and additional outflows are averaged the same way for regular and irregular series.

1. The time window is [PeriodEnd - Duration, PeriodEnd].
2. The series is treated as stepped "end-of-period". Each sample value applies to the interval ending at its timestamp.
3. Multiply each value by the length of its interval inside the window and sum the products.
4. Divide by the total covered time. Partial coverage can produce an average.

Storage change over the period (holdout term)
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

To compute d(Storage)/dt as a flow:

1. Convert or rate the input to storage (m^3) if using poolStage; otherwise use storageVolume directly.
2. Determine storage at the period end and at one duration earlier:
   - If exact samples do not exist at those endpoints, linearly interpolate between the adjacent samples.
3. Compute delta-storage: Stor_end - Stor_prev.
4. Divide by the duration in seconds to obtain a rate (e.g., cms).


Final inflow calculation
~~~~~~~~~~~~~~~~~~~~~~~~

For each aggregate period:

- Start with the period-averaged release, or zero if both release inputs are omitted.
- Add the holdout term d(Storage)/dt.
- For each configured additional outflow series, compute its period average and add to the sum.
- Write the total to the "inflow" output at the period end time.


Configuration tips
~~~~~~~~~~~~~~~~~~

- Choose a regular average output series with a non-zero duration. For example, ``Ave.15Minutes.3Hours``
  gives a three-hour calculation window at a 15-minute cadence.
- If your input release is measured as tailwater stage, provide a suitable rating spec via ``tailwaterToReleaseRating``.
- If you use pool elevation, provide ``stagePoolStorageRating`` for Elev-to-Storage conversion.

Example property values (illustrative)
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

- tailwaterToReleaseRating: ``<LOC>.Stage;Flow.Linear.<VERSION>``
- stagePoolStorageRating: ``<LOC>.Elev;Stor.Linear.<VERSION>``

.. note::
   A missing required rating property or a rating load failure stops the computation.


Implementation notes
~~~~~~~~~~~~~~~~~~~~

The following notes document the current computation configuration and timing behavior. They are primarily useful
when creating or updating integration-test computations.

Comp.xml setup
^^^^^^^^^^^^^^

Create ``CompParm`` entries only for the input roles and output role used by the computation. Each ``CompParm``
identifies its source TSID through ``SiteDataType``, ``Interval``, and ``TableSelector``; the Java ``double`` input
field does not contain a TSID. Do not add empty placeholder ``CompParm`` entries for unused alternatives.

For example, this configures the ``releaseFlow`` role with an irregular direct-release series:

.. code-block:: xml

   <CompParm roleName="releaseFlow">
     <SiteDataType>
       <SiteName NameType="CWMS">BLU</SiteName>
       <DataType Standard="CWMS" code="Flow-Out"/>
     </SiteDataType>
     <Interval>0</Interval>
     <TableSelector>Inst.0.MIXED-COMPUTED-REV</TableSelector>
     <DeltaT>0</DeltaT>
     <DeltaTUnits>Seconds</DeltaTUnits>
   </CompParm>

For irregular inputs that may not have a value at another input's timestamp, set the corresponding missing-data
property to ``IGNORE``:

.. code-block:: xml

   <CompProperty name="releaseFlow_MISSING">IGNORE</CompProperty>
   <CompProperty name="storageVolume_MISSING">IGNORE</CompProperty>
   <CompProperty name="additionalOutflow1_MISSING">IGNORE</CompProperty>

Add the same ``<role>_MISSING`` property for configured irregular ``tailwaterStage`` or ``poolStage`` inputs.

Offset behavior
^^^^^^^^^^^^^^^

The framework uses input timestamps as candidate calculation ends. An existing CWMS output TSID
uses its stored UTC offset to decide which candidates may write. For example, a 15-minute output with offset zero
writes at ``:00``, ``:15``, ``:30``, and ``:45``. Ensure input data contains timestamps on the desired cadence.

For a new output TSID with no persisted UTC offset, the algorithm selects the offset of the first candidate
before checking whether it has enough data. If that candidate is ``00:20``, a 15-minute output can be phased at ``:05``, ``:20``, ``:35``, and
``:50``. ``ValidStart`` and ``ValidEnd`` constrain the run, but do not create candidate timestamps.
