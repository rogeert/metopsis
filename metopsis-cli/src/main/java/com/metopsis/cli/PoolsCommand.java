package com.metopsis.cli;

import com.metopsis.api.PoolView;
import com.metopsis.client.MetopsisClient;
import java.util.List;
import picocli.CommandLine.Command;

@Command(name = "pools", mixinStandardHelpOptions = true, description = "Resource pools of the server: permits in use out of capacity.")
final class PoolsCommand extends RemoteCommand {

  @Override
  int run(MetopsisClient client) throws InterruptedException {
    List<PoolView> pools = client.pools();
    if (structured()) {
      output.print(pools, out);
      return ExitCodes.OK;
    }
    Table table = new Table("NAME", "IN USE", "CAPACITY");
    pools.forEach(p -> table.add(p.name(), Integer.toString(p.inUse()), Integer.toString(p.capacity())));
    table.print(out);
    return ExitCodes.OK;
  }
}
