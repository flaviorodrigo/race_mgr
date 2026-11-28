import React from 'react';
import {useDispatch, useSelector} from 'react-redux';
import {styled, useTheme, ThemeProvider} from '@mui/material/styles';
import useMediaQuery from '@mui/material/useMediaQuery';
import Stack from '@mui/material/Stack';
import Chip from '@mui/material/Chip';
import CircularProgress from '@mui/material/CircularProgress';
import CssBaseline from '@mui/material/CssBaseline';
import MuiDrawer from '@mui/material/Drawer';
import Box from '@mui/material/Box';
import MuiAppBar, {AppBarProps as MuiAppBarProps} from '@mui/material/AppBar';
import Toolbar from '@mui/material/Toolbar';
import RaceMgrApi from '../../api/RaceMgrApi';
import List from '@mui/material/List';
import Typography from '@mui/material/Typography';
import theme from '../../theme';
import ColorModeToggle from './ColorModeToggle';
import SkinToggle from './SkinToggle';
import {SkinProvider, useSkin} from '../../skin/skin';
import racingTheme from '../../skin/racingTheme';
import RacingBackdrop from '../../skin/RacingBackdrop';
import ImageCredits from '../../skin/ImageCredits';
import Divider from '@mui/material/Divider';
import IconButton from '@mui/material/IconButton';
import Tooltip from '@mui/material/Tooltip';
import Container from '@mui/material/Container';

import LeaderBoard from '../Leaderboard/LeaderBoard';
import RacesPage from '../Leaderboard/RacesPage';
import SinglePlayerPage from '../Leaderboard/SinglePlayerPage';
import RacePage from '../Leaderboard/RacePage';
import DriverPage from '../Leaderboard/DriverPage';
import LiveTiming from '../Live/LiveTiming';
import Records from '../Leaderboard/Records';
import ManageServer from '../ManageServer/ManageServer';
import Login from '../Login/Login';
import SimhubAuthPage from '../Login/SimhubAuthPage';

import ListItemButton from '@mui/material/ListItemButton';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Footer from './Footer';

import {
	BrowserRouter as Router,
	Routes, Route, Link as RouterLink,
} from 'react-router-dom';

import MenuIcon from '@mui/icons-material/Menu';
import ChevronLeftIcon from '@mui/icons-material/ChevronLeft';
import BarChartIcon from '@mui/icons-material/BarChart';
import FlagIcon from '@mui/icons-material/Flag';
import PersonIcon from '@mui/icons-material/Person';
import TimerIcon from '@mui/icons-material/Timer';
import EmojiEventsIcon from '@mui/icons-material/EmojiEvents';
import PermDataSettingIcon from '@mui/icons-material/PermDataSetting';
import LoginIcon from '@mui/icons-material/Login';
import LogoutIcon from '@mui/icons-material/Logout';
import ServerStopped from '../ErrorStates/ServerStopped';
import ServerConfigError from '../ErrorStates/ServerConfigError';
import ServerStatusError from '../ErrorStates/ServerStatusError';
import FiberManualRecordIcon from '@mui/icons-material/FiberManualRecord';
import {getServerStatus, IServerStatusState} from '../../state/serverStatus';

const drawerWidth: number = 240;

interface AppBarProps extends MuiAppBarProps {
  open?: boolean;
}

// On wide screens the app bar shifts right when the (mini) drawer is expanded
const AppBar = styled(MuiAppBar, {
	shouldForwardProp: prop => prop !== 'open',
})<AppBarProps>(({theme, open}) => ({
	zIndex: theme.zIndex.drawer + 1,
	transition: theme.transitions.create(['width', 'margin'], {
		easing: theme.transitions.easing.sharp,
		duration: theme.transitions.duration.leavingScreen,
	}),
	...(open && {
		marginLeft: drawerWidth,
		width: `calc(100% - ${drawerWidth}px)`,
		transition: theme.transitions.create(['width', 'margin'], {
			easing: theme.transitions.easing.sharp,
			duration: theme.transitions.duration.enteringScreen,
		}),
	}),
}));

const Drawer = styled(MuiDrawer, {shouldForwardProp: prop => prop !== 'open'})(
	({theme, open}) => ({
		'& .MuiDrawer-paper': {
			position: 'relative',
			whiteSpace: 'nowrap',
			width: drawerWidth,
			transition: theme.transitions.create('width', {
				easing: theme.transitions.easing.sharp,
				duration: theme.transitions.duration.enteringScreen,
			}),
			boxSizing: 'border-box',
			...(!open && {
				overflowX: 'hidden',
				transition: theme.transitions.create('width', {
					easing: theme.transitions.easing.sharp,
					duration: theme.transitions.duration.leavingScreen,
				}),
				width: theme.spacing(7),
				[theme.breakpoints.up('sm')]: {
					width: theme.spacing(9),
				},
			}),
		},
	}),
);

// Router link that looks like plain text in the nav
const NavLink = styled(RouterLink)({
	textDecoration: 'none',
	color: 'inherit',
});

interface INavItemsProps {
	isAuthenticated: boolean,
	onNavigate?: () => void,
}

const NavItems = ({isAuthenticated, onNavigate}: INavItemsProps) => (
	<List component="nav">
		<NavLink to="/" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<BarChartIcon />
				</ListItemIcon>
				<ListItemText primary="Leader Board" />
			</ListItemButton>
		</NavLink>

		<NavLink to="/races" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<FlagIcon />
				</ListItemIcon>
				<ListItemText primary="Races" />
			</ListItemButton>
		</NavLink>

		<NavLink to="/records" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<EmojiEventsIcon />
				</ListItemIcon>
				<ListItemText primary="Records" />
			</ListItemButton>
		</NavLink>

		<NavLink to="/live" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<TimerIcon />
				</ListItemIcon>
				<ListItemText primary="Live Timing" />
			</ListItemButton>
		</NavLink>

		{isAuthenticated
		&& <NavLink to="/single-player" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<PersonIcon />
				</ListItemIcon>
				<ListItemText primary="Single Player" />
			</ListItemButton>
		</NavLink>
		}

		{isAuthenticated
		&& <NavLink to="/manageserver" onClick={onNavigate}>
			<ListItemButton>
				<ListItemIcon>
					<PermDataSettingIcon />
				</ListItemIcon>
				<ListItemText primary="Manage Server" />
			</ListItemButton>
		</NavLink>
		}
	</List>
);

const getHeaderStatusBadge = (serverStatus: IServerStatusState) => {
	if (!serverStatus.hasLoaded) {
		return null;
	}

	if (!serverStatus.isRunning) {
		return {
			label: 'Server Offline',
			tooltip: 'Game server HTTP API is offline',
			color: '#f44336',
			spinning: false,
		};
	}

	if (serverStatus.steamStatus === 'REACHABLE') {
		const listing = serverStatus.steamListing;
		const details = listing
			? `${listing.name} (${listing.addr})${listing.map ? ` · ${listing.map}` : ''} · ${listing.players}/${listing.maxPlayers} players`
			: 'Server is reachable on Steam Master Server';

		return {
			label: 'Online · Steam',
			tooltip: details,
			color: '#4caf50',
			spinning: false,
		};
	}

	if (serverStatus.steamStatus === 'CHECKING') {
		return {
			label: 'Checking Steam…',
			tooltip: 'Server backend is up; checking Steam Master Server reachability...',
			color: '#ff9800',
			spinning: true,
		};
	}

	if (serverStatus.steamStatus === 'UNLISTED') {
		return {
			label: 'Backend Up · Not on Steam',
			tooltip: 'Server backend HTTP API is up, but not listed on Steam Master Server yet',
			color: '#ff9800',
			spinning: false,
		};
	}

	return {
		label: 'Server Online',
		tooltip: 'Game server HTTP API is online',
		color: '#4caf50',
		spinning: false,
	};
};

const DashboardContent = () => {
	const muiTheme = useTheme();
	const {racing} = useSkin();
	const dispatch = useDispatch();
	const serverStatus = useSelector((state: any) => state.serverStatus) as IServerStatusState;
	// Phones and small tablets get an overlay drawer instead of a permanent one
	const isCompact = useMediaQuery(muiTheme.breakpoints.down('md'));

	const [open, setOpen] = React.useState(true);
	const [mobileOpen, setMobileOpen] = React.useState(false);
	// Start from the session marker so a reload on an admin page doesn't bounce to the login page first
	const [isAuthenticated, setIsAuthenticated] = React.useState(() => new RaceMgrApi().hasSession());
	const [currentUser, setCurrentUser] = React.useState<{username: string, role: string} | null>(null);

	React.useEffect(() => {
		if (!isAuthenticated) {
			setCurrentUser(null);

			return;
		}

		const rmApi = new RaceMgrApi();
		rmApi.makeApiCall({url: `${rmApi.getBaseApiUrl()}/admin/me`, method: 'get'})
			.then(res => {
				const me = res?.data?.data;
				if (me?.username) {
					setCurrentUser({username: me.username, role: me.role ?? ''});
				}
			})
			.catch(() => setCurrentUser(null));
	}, [isAuthenticated]);

	React.useEffect(() => {
		dispatch(getServerStatus());
		const timer = setInterval(() => {
			dispatch(getServerStatus());
		}, 15000);
		return () => clearInterval(timer);
	}, [dispatch]);

	const statusBadge = getHeaderStatusBadge(serverStatus);

	const toggleDrawer = () => {
		if (isCompact) {
			setMobileOpen(!mobileOpen);
		} else {
			setOpen(!open);
		}
	};

	const handleLogout = async () => {
		await new RaceMgrApi().doLogout();
		setIsAuthenticated(false);
	};

	const showMenuButton = isCompact || !open;

	return (
		<Router>
			<Box sx={{display: 'flex'}}>
				<CssBaseline enableColorScheme />
				{racing && <RacingBackdrop />}
				<AppBar position="absolute" open={open && !isCompact} color="primary" enableColorOnDark>
					<Toolbar sx={{pr: {xs: 1, sm: '24px'}}}>
						<IconButton
							edge="start"
							color="inherit"
							aria-label="open menu"
							onClick={toggleDrawer}
							sx={{
								marginRight: {xs: 1, sm: '36px'},
								...(!showMenuButton && {display: 'none'}),
							}}
						>
							<MenuIcon />
						</IconButton>
						{serverStatus.appVersion && (
							<Typography
								variant="caption"
								color="inherit"
								noWrap
								sx={{
									mr: 1.5,
									opacity: 0.8,
									fontWeight: 500,
									letterSpacing: 0.3,
									display: {xs: 'none', sm: 'block'},
								}}
							>
								{serverStatus.appVersion}
							</Typography>
						)}
						<Stack direction="row" spacing={1.5} sx={{flexGrow: 1, minWidth: 0, alignItems: 'center', justifyContent: 'center'}}>
							<Typography component="h1" variant="h6" color="inherit" noWrap>
								Race Manager
							</Typography>
							<Box component="img" src="/race_mgr_logo.png" alt="" sx={{height: 36, display: {xs: 'none', sm: 'block'}}} />
						</Stack>

						{statusBadge && (
							<Tooltip title={statusBadge.tooltip}>
								<Chip
									size="small"
									variant="outlined"
									icon={statusBadge.spinning
										? <CircularProgress size={12} sx={{color: statusBadge.color, ml: '6px !important'}} />
										: <FiberManualRecordIcon sx={{fontSize: 12, color: `${statusBadge.color} !important`}} />
									}
									label={statusBadge.label}
									sx={{
										mr: 1,
										color: 'inherit',
										bgcolor: 'rgba(0, 0, 0, 0.22)',
										borderColor: 'rgba(255, 255, 255, 0.28)',
										fontWeight: 500,
										'& .MuiChip-label': {
											px: 1,
										},
									}}
								/>
							</Tooltip>
						)}

						<SkinToggle />
						{/* The racing look is always dark */}
						{!racing && <ColorModeToggle />}

						{!isAuthenticated
						&& <Tooltip title="Login">
							<IconButton color="inherit" aria-label="Login" component={RouterLink} to="/login">
								<LoginIcon />
							</IconButton>
						</Tooltip>
						}

						{isAuthenticated && currentUser
						&& <Tooltip title={`Signed in as ${currentUser.username}${currentUser.role ? ` (${currentUser.role})` : ''}`}>
							<Chip
								size="small"
								variant="outlined"
								icon={<PersonIcon sx={{fontSize: 16, color: 'inherit !important'}} />}
								label={currentUser.role ? `${currentUser.username} · ${currentUser.role}` : currentUser.username}
								sx={{
									ml: 1,
									mr: 0.5,
									color: 'inherit',
									bgcolor: 'rgba(0, 0, 0, 0.22)',
									borderColor: 'rgba(255, 255, 255, 0.28)',
									fontWeight: 500,
									maxWidth: {xs: 140, sm: 260},
									display: {xs: 'none', sm: 'inline-flex'},
								}}
							/>
						</Tooltip>
						}

						{isAuthenticated
						&& <Tooltip title="Logout">
							<IconButton color="inherit" aria-label="Logout" onClick={handleLogout}>
								<LogoutIcon />
							</IconButton>
						</Tooltip>
						}
					</Toolbar>
				</AppBar>

				{isCompact
					? <MuiDrawer
						variant="temporary"
						open={mobileOpen}
						onClose={() => setMobileOpen(false)}
						ModalProps={{keepMounted: true}}
						sx={{'& .MuiDrawer-paper': {width: drawerWidth, boxSizing: 'border-box'}}}
					>
						<Toolbar sx={{display: 'flex', alignItems: 'center', justifyContent: 'flex-end', px: [1]}}>
							<IconButton onClick={() => setMobileOpen(false)} aria-label="close menu">
								<ChevronLeftIcon />
							</IconButton>
						</Toolbar>
						<Divider />
						<NavItems isAuthenticated={isAuthenticated} onNavigate={() => setMobileOpen(false)} />
					</MuiDrawer>
					: <Drawer variant="permanent" open={open}>
						<Toolbar sx={{display: 'flex', alignItems: 'center', justifyContent: 'flex-end', px: [1]}}>
							<IconButton onClick={toggleDrawer} aria-label="collapse menu">
								<ChevronLeftIcon />
							</IconButton>
						</Toolbar>
						<Divider />
						<NavItems isAuthenticated={isAuthenticated} />
					</Drawer>
				}

				<Box
					component="main"
					sx={{
						bgcolor: racing ? 'transparent' : 'background.default',
						flexGrow: 1,
						minWidth: 0, // Lets wide tables scroll inside instead of stretching the page
						height: '100vh',
						overflow: 'auto',
					}}
				>
					<Toolbar />
					<Container maxWidth="lg" sx={{mt: {xs: 2, md: 4}, mb: 4, px: {xs: 1.5, sm: 3}}}>
						<Routes>
							<Route path="/" element={<LeaderBoard />} />
							<Route path="/races" element={<RacesPage />} />
							<Route path="/single-player" element={<SinglePlayerPage />} />
							<Route path="/manageServer" element={<ManageServer isAuthenticated={isAuthenticated} />} />
							<Route path="/live" element={<LiveTiming />} />
							<Route path="/records" element={<Records />} />
							<Route path="/about-images" element={<ImageCredits />} />
							<Route path="/driver/:name" element={<DriverPage />} />
							<Route path="/race/:raceId" element={<RacePage />} />
							<Route path="/login" element={<Login isAuthenticated={isAuthenticated} setIsAuthenticated={setIsAuthenticated} />} />
							<Route path="/simhub-auth" element={<SimhubAuthPage />} />
							<Route path="/serverstopped" element={<ServerStopped />} />
							<Route path="/serverconfigerror" element={<ServerConfigError />} />
							<Route path="/serverstatuserror" element={<ServerStatusError />} />
						</Routes>
						<Footer />
					</Container>
				</Box>
			</Box>
		</Router>
	);
};

const Themed = () => {
	const {racing} = useSkin();
	return (
		<ThemeProvider theme={racing ? racingTheme : theme}>
			<DashboardContent />
		</ThemeProvider>
	);
};

export default function Dashboard() {
	return (
		<SkinProvider>
			<Themed />
		</SkinProvider>
	);
}
