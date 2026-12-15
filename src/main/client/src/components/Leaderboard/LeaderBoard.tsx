
import React, {useEffect, useState} from 'react';

import {useDispatch, useSelector} from 'react-redux';
import {getServerConfig} from '../../state/serverConfig';
import {getServerStatus} from '../../state/serverStatus';

import {getSessions, setSelectedSessionId} from '../../state/sessions';
import {getRotations, setSelectedRotationId} from '../../state/rotations';

import _ from 'lodash';

import {fetchRaceData} from './utilities';

import ServerStopped from '../ErrorStates/ServerStopped';

import AdvancedFiltersDialog from './AdvancedFiltersDialog';

import SessionsFilter from './ServerConfig/SessionsFilter';
import DateFilter from './DateFilter';
import RaceResults from './RaceResults';
import RoundPoints from './RoundPoints';
import FastestLaps from './FastestLaps';
import TeamStandings from './TeamStandings';
import LiveStrip from '../Live/LiveStrip';
import RaceSummary from './RaceSummary';

import {IRace} from './interfaces';
import {IAdvancedFilter} from './AdvancedFiltersDialog';

import Paper from '@mui/material/Paper';
import Link from '@mui/material/Link';
import Typography from '@mui/material/Typography';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import Alert from '@mui/material/Alert';
import Dialog from '@mui/material/Dialog';
import DialogTitle from '@mui/material/DialogTitle';
import DialogContent from '@mui/material/DialogContent';
import DialogActions from '@mui/material/DialogActions';
import EmojiEventsIcon from '@mui/icons-material/EmojiEvents';
import LockIcon from '@mui/icons-material/Lock';
import LockOpenIcon from '@mui/icons-material/LockOpen';

import Backdrop from '@mui/material/Backdrop';
import CircularProgress from '@mui/material/CircularProgress';
import ServerConfigError from '../ErrorStates/ServerConfigError';
import {computeStandings} from '../../utils/standings';
import {closeRaceSession, IHumanStanding, reopenRaceSession} from '../Live/adminApi';
import {useRole} from '../Live/useRole';

export const defaultAdvancedFilter:IAdvancedFilter = {
	humanPlayers: [0, 32],
	gridSize: [0, 32],
	aiStrength: [0, 100],
};

const LeaderBoard:React.FC = () => {
	const dispatch = useDispatch();
	const {serverConfig, serverStatus, sessions, rotations} = useSelector((state:any) => state);
	const [fetchingData, setFetchingData] = useState(false);

	// Filter State
	const [startDate, setStartDate] = useState(0);
	const [endDate, setEndDate] = useState(0);
	const [advancedFilterIsOpen, setAdvancedFilterIsOpen] = useState(false);
	const [advancedFilters, setAdvancedFilters] = useState<IAdvancedFilter>(defaultAdvancedFilter);

	const [selectedSessionId, setSelectedSessionId] = useState('');
	const [selectedRotationId, setSelectedRotationId] = useState('');

	const [races, setRaces] = useState<IRace[]>([]);
	const [filteredRaces, setFilteredRaces] = useState<IRace[]>([]);
	const [refresh, setRefresh] = useState(0);
	const [closeDialogOpen, setCloseDialogOpen] = useState(false);
	const [closingBusy, setClosingBusy] = useState(false);

	const {role} = useRole();
	const isAdmin = role === 'ADMIN';
	const selectedSession = sessions.sessions?.find((s: any) => s.id === selectedSessionId);
	const scoring = selectedSession?.scoring ?? null;
	// Voided races stay in the list but don't count
	const scoredRaces = filteredRaces.filter(r => !r.voided);
	const voidedCount = filteredRaces.length - scoredRaces.length;
	const leaderRow = scoredRaces.length > 0 ? computeStandings(scoredRaces, scoring).rows[0] : undefined;

	const buildHumanStandings = (): Array<IHumanStanding> => {
		if (scoredRaces.length === 0) {
			return [];
		}

		const humanNames = new Set<string>();
		for (const race of scoredRaces) {
			for (const rr of race.raceResults) {
				if (rr.isPlayer) {
					humanNames.add(rr.driverName);
				}
			}
		}

		const standings = computeStandings(scoredRaces, scoring).rows;
		const result: Array<IHumanStanding> = [];
		standings.forEach((row, idx) => {
			if (!humanNames.has(row.name)) {
				return;
			}

			let wins = 0;
			let podiums = 0;
			let raceCount = 0;
			for (const race of scoredRaces) {
				const rr = race.raceResults.find(x => x.driverName === row.name);
				if (rr) {
					raceCount++;
					if (rr.finishPosition === 1) {
						wins++;
					}

					if (rr.finishPosition >= 1 && rr.finishPosition <= 3) {
						podiums++;
					}
				}
			}

			result.push({
				name: row.name,
				rank: idx + 1,
				points: row.total,
				wins,
				podiums,
				races: raceCount,
			});
		});
		return result;
	};

	const handleCloseSession = async () => {
		if (!selectedSessionId || selectedSessionId === 'All') {
			return;
		}

		setClosingBusy(true);
		const res = await closeRaceSession(selectedSessionId, leaderRow?.name ?? null, leaderRow?.total ?? null, buildHumanStandings());
		setClosingBusy(false);
		setCloseDialogOpen(false);
		if (res.ok) {
			dispatch(getSessions());
		}
	};

	const handleReopenSession = async () => {
		if (!selectedSessionId || selectedSessionId === 'All') {
			return;
		}

		setClosingBusy(true);
		const res = await reopenRaceSession(selectedSessionId);
		setClosingBusy(false);
		if (res.ok) {
			dispatch(getSessions());
		}
	};

	useEffect(() => {
		dispatch(getServerStatus());
		dispatch(getServerConfig());
		dispatch(getSessions());
		dispatch(getRotations());
	}, []);

	useEffect(() => {
		setSelectedSessionId(serverConfig.activeRaceSessionId);
	}, [serverConfig.activeRaceSessionId]);

	useEffect(() => {
		setSelectedRotationId(serverConfig.activeRaceRotationId);
	}, [serverConfig.activeRaceRotationId]);

	useEffect(() => {
		if (!selectedSessionId || !selectedRotationId) {
			setRaces([]);
			return;
		}

		setFetchingData(true);
		const scoring = sessions.sessions?.find((s: any) => s.id === selectedSessionId)?.scoring;
		fetchRaceData(selectedSessionId, selectedRotationId, scoring).then(r => {
			const raceResults = (r as Array<IRace>)?.filter(r => r.finished === true);

			if (!raceResults || raceResults.length === 0) {
				setRaces([]);
				setFetchingData(false);
				return;
			}

			const sortedResults = _.orderBy(raceResults, ['startDate'], 'asc');
			const firstRace = sortedResults[0];
			const lastRace = sortedResults[raceResults.length - 1];

			setStartDate(firstRace?.startDate);
			setEndDate(lastRace?.endDate);
			setRaces(raceResults);
			setFetchingData(false);
		});
	}, [selectedRotationId, selectedSessionId, sessions.sessions, refresh]);

	useEffect(() => {
		let newResults = races.filter(r => r.startDate >= startDate && r.endDate <= endDate);
		newResults = newResults.filter(
			rr => rr.raceResults.filter(r => r.isPlayer === true).length >= advancedFilters.humanPlayers[0]
				&& rr.raceResults.filter(r => r.isPlayer === true).length <= advancedFilters.humanPlayers[1],
		);
		// A race that doesn't record the AI strength (the ams2_stats addon doesn't) is never filtered out by it
		newResults = newResults.filter(nr => nr.aiStrength === undefined || nr.aiStrength === null || (nr.aiStrength >= advancedFilters.aiStrength[0] && nr.aiStrength <= advancedFilters.aiStrength[1]));
		newResults = newResults.filter(nr => nr.gridSize >= advancedFilters.gridSize[0] && nr.gridSize <= advancedFilters.gridSize[1]);

		setFilteredRaces(newResults);
	}, [startDate, endDate, races, advancedFilters]);

	return (
		!serverStatus.isLoading && !serverStatus.isRunning ? <ServerStopped />
			:	!serverConfig.isLoading && (!serverConfig.activeRaceSessionId || !serverConfig.activeRaceRotationId) ? <ServerConfigError />

				: <Paper sx={{
					p: 2,
					pb: 5,
					display: 'flex',
					flexDirection: 'column',
				}}>
					<Typography variant="overline" align="left" color="text.secondary" sx={{lineHeight: 1.5}}>Leader Board</Typography>
					<Stack direction="row" spacing={2} sx={{alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', mb: 1}}>
						<Stack direction="row" spacing={1.5} sx={{alignItems: 'center'}}>
							<Typography variant="h5" component="h2" align="left">
								{selectedSession?.name ?? 'Leader Board'}
							</Typography>
							{selectedSession?.closed && <Chip icon={<LockIcon />} label="Closed" size="small" color="default" />}
						</Stack>
						{isAdmin && selectedSession && selectedSessionId !== 'All' && (
							selectedSession.closed
								? <Button size="small" variant="outlined" startIcon={<LockOpenIcon />} disabled={closingBusy} onClick={handleReopenSession}>Reopen Session</Button>
								: <Button size="small" variant="contained" startIcon={<LockIcon />} disabled={closingBusy} onClick={() => setCloseDialogOpen(true)}>Close Session</Button>
						)}
					</Stack>
					{selectedSession?.closed && (
						<Alert icon={<EmojiEventsIcon fontSize="inherit" />} severity="success" sx={{mb: 2}}>
							{selectedSession.winnerName
								? <>Session closed — Champion: <strong>{selectedSession.winnerName}</strong>{selectedSession.winnerPoints !== null && selectedSession.winnerPoints !== undefined ? ` (${selectedSession.winnerPoints} pts)` : ''}</>
								: 'Session closed — Final standings.'}
						</Alert>
					)}

					<Typography variant="subtitle1" align="left" gutterBottom={true}>
						<SessionsFilter
							selectedSessionId={selectedSessionId}
							setSelectedSessionId={setSelectedSessionId}
							selectedRotationId={selectedRotationId}
							setSelectedRotationId={setSelectedRotationId}/>
					</Typography>

					<Typography variant="subtitle1" align="left" gutterBottom={true}>
						<DateFilter
							currentSessionId={serverConfig.activeRaceSessionId}
							startDate ={startDate}
							setStartDate={setStartDate}
							endDate ={endDate}
							setEndDate={setEndDate}
						/>
					</Typography>

					<Typography align="left">
						<Link
							component="button"
							variant="body2"
							underline="none"
							onClick={() => {
								setAdvancedFilterIsOpen(!advancedFilterIsOpen);
							}}
						>
					Advanced Filters
						</Link>
					</Typography>

					<LiveStrip />

					<Typography variant="h6" sx={{mt: 2, mb: 2}}>
						{scoredRaces.length} Races{voidedCount > 0 ? ` (${voidedCount} voided)` : ''}
					</Typography>

					{filteredRaces.length > 0
					&& <Stack spacing={4} sx={{mb: 3}}>
						<Box>
							<Typography variant="h6" align="left">Session Leaders</Typography>
							<RaceSummary filteredRaces={scoredRaces} scoring={scoring} sessionId={selectedSessionId} />
						</Box>
						{scoring?.teams && scoring.teams.length > 0
						&& <Box>
							<Typography variant="h6" align="left">Team Standings</Typography>
							<TeamStandings filteredRaces={scoredRaces} scoring={scoring} />
						</Box>
						}
						<Box>
							<Typography variant="h6" align="left">Points by Round</Typography>
							<RoundPoints filteredRaces={scoredRaces} scoring={scoring} />
						</Box>
						<Box>
							<Typography variant="h6" align="left">Fastest Laps</Typography>
							<FastestLaps filteredRaces={scoredRaces} />
						</Box>
						<Box>
							<Typography variant="h6" align="left">Race Summary</Typography>
							<RaceResults filteredRaces={filteredRaces} onChanged={() => setRefresh(r => r + 1)} />
						</Box>
					</Stack>
					}
					< AdvancedFiltersDialog open={advancedFilterIsOpen} setOpen={setAdvancedFilterIsOpen} advancedFilters={advancedFilters} setAdvancedFilters={setAdvancedFilters} />
					<Dialog open={closeDialogOpen} onClose={() => !closingBusy && setCloseDialogOpen(false)} maxWidth="xs" fullWidth>
						<DialogTitle>Close Session</DialogTitle>
						<DialogContent>
							<Typography variant="body2" sx={{mb: 1.5}}>
								Close <strong>{selectedSession?.name}</strong> and lock in the final standings?
							</Typography>
							{leaderRow
								? <Alert icon={<EmojiEventsIcon fontSize="inherit" />} severity="info">
									Winner: <strong>{leaderRow.name}</strong> ({leaderRow.total} pts)
								</Alert>
								: <Alert severity="warning">No scored races found yet; the session will be closed without a winner.</Alert>}
						</DialogContent>
						<DialogActions>
							<Button onClick={() => setCloseDialogOpen(false)} disabled={closingBusy}>Cancel</Button>
							<Button variant="contained" onClick={handleCloseSession} disabled={closingBusy}>
								{leaderRow ? 'Close & Crown Winner' : 'Close Session'}
							</Button>
						</DialogActions>
					</Dialog>
					<Backdrop
						sx={{color: '#fff', zIndex: theme => theme.zIndex.drawer + 1}}
						open={ fetchingData || serverConfig.isLoading || sessions.isLoading || rotations.isLoading }
					>
						<CircularProgress color="inherit" />
					</Backdrop>
				</Paper>
	);
};

export default LeaderBoard;
