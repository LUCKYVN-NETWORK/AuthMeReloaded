package fr.xephi.authme.settings;

import com.google.common.io.Files;
import fr.xephi.authme.TestHelper;
import fr.xephi.authme.platform.TeleportAdapter;
import fr.xephi.authme.service.PluginHookService;
import fr.xephi.authme.settings.properties.RestrictionSettings;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Test for {@link SpawnLoader}.
 */
@ExtendWith(MockitoExtension.class)
class SpawnLoaderTest {

    private SpawnLoader spawnLoader;

    @Mock
    private Settings settings;

    @Mock
    private PluginHookService pluginHookService;

    @Mock
    private TeleportAdapter teleportAdapter;

    @TempDir
    File testFolder;

    @BeforeAll
    static void setUpLogger() {
        TestHelper.setupLogger();
    }

    @BeforeEach
    void setup() throws IOException {
        // Copy test config into a new temporary folder
        File source = TestHelper.getJarFile(TestHelper.PROJECT_ROOT + "settings/spawn-firstspawn.yml");
        File destination = new File(testFolder, "spawn.yml");
        Files.copy(source, destination);

        // Create a settings mock with default values
        given(settings.getProperty(RestrictionSettings.SPAWN_PRIORITY))
            .willReturn("authme, essentials, multiverse, default");
        spawnLoader = new SpawnLoader(testFolder, settings, pluginHookService, teleportAdapter);
    }

    @Test
    void shouldSetSpawn() {
        // given
        World world = mock(World.class);
        given(world.getName()).willReturn("new_world");
        Location newSpawn = new Location(world, 123, 45.0, -67.89);

        // when
        boolean result = spawnLoader.setSpawn(newSpawn);

        // then
        assertThat(result, equalTo(true));
        YamlConfiguration configuration = YamlConfiguration.loadConfiguration(new File(testFolder, "spawn.yml"));
        assertThat(configuration.getDouble("spawn.x"), equalTo(123.0));
        assertThat(configuration.getDouble("spawn.y"), equalTo(45.0));
        assertThat(configuration.getDouble("spawn.z"), equalTo(-67.89));
        assertThat(configuration.getString("spawn.world"), equalTo("new_world"));
    }

    @Test
    void shouldReturnBedSpawnLocationForDeadPlayer() {
        // given
        Player player = mock(Player.class);
        given(player.getHealth()).willReturn(0.0);
        World world = mock(World.class);
        Location bedSpawnLocation = new Location(world, 10.0, 70.0, -3.0);
        given(teleportAdapter.getPlayerRespawnLocation(player)).willReturn(bedSpawnLocation);

        // when
        Location result = spawnLoader.getPlayerLocationOrSpawn(player);

        // then
        assertThat(result, equalTo(bedSpawnLocation));
    }

    @Test
    void shouldFallbackToConfiguredSpawnIfDeadPlayerHasNoRespawnLocation() {
        // given
        given(settings.getProperty(RestrictionSettings.SPAWN_PRIORITY)).willReturn("default");
        spawnLoader.reload();

        Player player = mock(Player.class);
        given(player.getHealth()).willReturn(0.0);
        given(teleportAdapter.getPlayerRespawnLocation(player)).willReturn(null);
        World world = mock(World.class);
        Location worldSpawn = new Location(world, 5.0, 65.0, 5.0);
        given(player.getWorld()).willReturn(world);
        given(world.getSpawnLocation()).willReturn(worldSpawn);

        // when
        Location result = spawnLoader.getPlayerLocationOrSpawn(player);

        // then
        assertThat(result, equalTo(worldSpawn));
    }

    @Test
    void shouldFallbackToConfiguredSpawnIfRespawnLocationCannotBeRead() {
        // given
        given(settings.getProperty(RestrictionSettings.SPAWN_PRIORITY)).willReturn("default");
        spawnLoader.reload();

        Player player = mock(Player.class);
        given(player.getHealth()).willReturn(0.0);
        given(teleportAdapter.getPlayerRespawnLocation(player)).willThrow(IllegalStateException.class);
        World world = mock(World.class);
        Location worldSpawn = new Location(world, 5.0, 65.0, 5.0);
        given(player.getWorld()).willReturn(world);
        given(world.getSpawnLocation()).willReturn(worldSpawn);

        // when
        Location result = spawnLoader.getPlayerLocationOrSpawn(player);

        // then
        assertThat(result, equalTo(worldSpawn));
    }

    @Test
    void shouldReturnExactWorldSpawnForServerPriority() {
        // given
        given(settings.getProperty(RestrictionSettings.SPAWN_PRIORITY)).willReturn("server");
        spawnLoader.reload();

        World world = mock(World.class);
        Location worldSpawn = new Location(world, 100.0, 64.0, 200.0, 45.0f, 10.0f);
        given(world.getSpawnLocation()).willReturn(worldSpawn);

        // when
        Location result = spawnLoader.getSpawnLocation(world);

        // then - spawn lock: always the exact world spawn, the spawnRadius gamerule is never consulted
        assertThat(result, equalTo(worldSpawn));
        verify(world, never()).getGameRuleValue(any(GameRule.class));
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
    }

    @Test
    void shouldIgnoreNullCandidateWorldSpawnLocations() {
        // given
        given(settings.getProperty(RestrictionSettings.SPAWN_PRIORITY)).willReturn("default");
        spawnLoader.reload();

        World world = mock(World.class);
        Location worldSpawn = new Location(world, 0.0, 0.0, 0.0);
        given(world.getSpawnLocation()).willReturn(worldSpawn);

        World candidateWorld = mock(World.class);
        given(candidateWorld.getSpawnLocation()).willReturn(null);

        // when
        Location result;
        try (MockedStatic<Bukkit> bukkitMock = mockStatic(Bukkit.class)) {
            bukkitMock.when(Bukkit::getWorlds).thenReturn(List.of(candidateWorld));
            result = spawnLoader.getSpawnLocation(world);
        }

        // then
        assertThat(result, equalTo(worldSpawn));
    }

}
